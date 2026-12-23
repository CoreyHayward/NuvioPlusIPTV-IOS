#!/usr/bin/env python3
"""Fail-closed validation for an existing GitHub Actions IPA artifact."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import plistlib
import re
import shutil
import stat
import struct
import tempfile
import zipfile
from datetime import datetime, timezone
from pathlib import Path, PurePosixPath
from typing import Any


REPOSITORY_WORKFLOW = ".github/workflows/build-ios-ipa.yml"
REUSABLE_BUILD_WORKFLOW = ".github/workflows/ios-build-ipa.yml"
EXPECTED_BUNDLE_ID = "com.nuvio.iptv.app"
EXPECTED_WIDGET_BUNDLE_ID = "com.nuvio.iptv.app.DownloadsWidgetExtension"
ARM64_CPU_TYPE = 0x0100000C
MAX_ZIP_ENTRIES = 20_000
MAX_ZIP_MEMBER_SIZE = 1024 * 1024 * 1024
MAX_ZIP_TOTAL_SIZE = 2 * 1024 * 1024 * 1024
MAX_MACHO_SIZE = 512 * 1024 * 1024
MAX_LOAD_COMMANDS_SIZE = 16 * 1024 * 1024

_THIN_MAGICS = {
    b"\xfe\xed\xfa\xce": (">", False),
    b"\xce\xfa\xed\xfe": ("<", False),
    b"\xfe\xed\xfa\xcf": (">", True),
    b"\xcf\xfa\xed\xfe": ("<", True),
}
_FAT_MAGICS = {
    b"\xca\xfe\xba\xbe": (">", False),
    b"\xbe\xba\xfe\xca": ("<", False),
    b"\xca\xfe\xba\xbf": (">", True),
    b"\xbf\xba\xfe\xca": ("<", True),
}
_MACHO_MAGICS = frozenset(_THIN_MAGICS) | frozenset(_FAT_MAGICS)


class ValidationError(ValueError):
    """Raised when artifact provenance or contents fail validation."""


def _require(condition: bool, message: str) -> None:
    if not condition:
        raise ValidationError(message)


def _is_safe_member_name(name: str) -> bool:
    if not name or "\x00" in name or "\\" in name or name.startswith("/"):
        return False
    normalized = name[:-1] if name.endswith("/") else name
    path = PurePosixPath(normalized)
    return bool(normalized) and not path.is_absolute() and all(
        part not in {"", ".", ".."} for part in path.parts
    )


def _artifact_name(app_version: str, build_number: str) -> str:
    return (
        f"NuvioPlusIptv-{app_version}-b{build_number}"
        "-release-ios-arm64-unsigned"
    )


def _parse_timestamp(value: Any) -> datetime:
    _require(isinstance(value, str) and value, "Artifact expiry is unavailable.")
    try:
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError as exc:
        raise ValidationError("Artifact expiry is not a valid timestamp.") from exc
    if parsed.tzinfo is None:
        raise ValidationError("Artifact expiry has no timezone.")
    return parsed.astimezone(timezone.utc)


def validate_provenance(
    run: dict[str, Any],
    artifact: dict[str, Any],
    *,
    workflow_id: int,
    repository: str,
    run_id: int,
    artifact_id: int,
    artifact_name: str,
    source_sha: str,
    app_version: str,
    build_number: str,
    now: datetime | None = None,
    checkout_log: str | None = None,
) -> tuple[str, int]:
    """Validate GitHub run and artifact API metadata, returning digest and size."""
    _require(re.fullmatch(r"[0-9a-f]{40}", source_sha) is not None, "Source SHA must be a full lowercase commit SHA.")
    _require(re.fullmatch(r"[A-Za-z0-9._-]+", app_version) is not None, "App version contains unsafe characters.")
    _require(re.fullmatch(r"[0-9]+", build_number) is not None, "Build number must be numeric.")
    _require(artifact_name == _artifact_name(app_version, build_number), "Artifact name does not match the requested version and build.")

    _require(run.get("id") == run_id, "Build run ID does not match.")
    _require(run.get("workflow_id") == workflow_id, "Run did not use the trusted build workflow.")
    _require(run.get("path") == REPOSITORY_WORKFLOW, "Run workflow path is not the trusted build-ios-ipa.yml.")
    _require(run.get("event") == "workflow_dispatch", "Trusted build run was not manually dispatched.")
    _require(run.get("status") == "completed" and run.get("conclusion") == "success", "Trusted build run did not complete successfully.")
    _require(run.get("head_sha") == source_sha, "Trusted build run source SHA does not match.")
    if run.get("name") != f"Build unsigned iOS IPA from {source_sha} (Release)":
        # A branch can move between dispatch and checkout. Require the actual
        # actions/checkout revision from the successful build job's logs.
        branch = run.get("head_branch")
        _require(isinstance(branch, str) and bool(branch) and
                 run.get("name") == f"Build unsigned iOS IPA from {branch} (Release)",
                 "Trusted build run was not configured for Release.")
        _require(isinstance(checkout_log, str), "Branch build requires checkout log evidence.")
        lines = checkout_log.splitlines()
        matches = [
            i for i, line in enumerate(lines)
            if re.fullmatch(r"\S+Z \[command\]\S*/git log -1 --format=%H", line)
        ]
        _require(len(matches) == 1 and matches[0] + 1 < len(lines) and
                 re.fullmatch(r"\S+Z " + re.escape(source_sha), lines[matches[0] + 1]) is not None,
                 "Branch build checkout revision does not match the tested source SHA.")
    _require(run.get("repository", {}).get("full_name", "").lower() == repository.lower(), "Build run belongs to another repository.")
    _require(run.get("head_repository", {}).get("full_name", "").lower() == repository.lower(), "Build source belongs to another repository.")

    referenced = run.get("referenced_workflows")
    _require(isinstance(referenced, list), "Build run does not identify its reusable workflow revision.")
    expected_reusable_suffix = f"{REUSABLE_BUILD_WORKFLOW}@{source_sha}"
    _require(
        any(
            isinstance(item, dict)
            and item.get("path", "").endswith(expected_reusable_suffix)
            and item.get("sha") == source_sha
            for item in referenced
        ),
        "Build run did not call the reusable IPA workflow from the source SHA.",
    )

    _require(artifact.get("id") == artifact_id, "Artifact ID does not match.")
    _require(artifact.get("name") == artifact_name, "Artifact name does not match.")
    _require(artifact.get("expired") is False, "Artifact is expired or expiry status is unavailable.")
    expiry = _parse_timestamp(artifact.get("expires_at"))
    current_time = now or datetime.now(timezone.utc)
    _require(expiry > current_time.astimezone(timezone.utc), "Artifact has expired.")
    digest = artifact.get("digest")
    _require(
        isinstance(digest, str) and re.fullmatch(r"sha256:[0-9a-f]{64}", digest) is not None,
        "GitHub artifact API did not provide a valid SHA-256 digest.",
    )
    size = artifact.get("size_in_bytes")
    _require(isinstance(size, int) and not isinstance(size, bool) and size > 0, "Artifact size is unavailable or invalid.")

    artifact_run = artifact.get("workflow_run")
    _require(isinstance(artifact_run, dict), "Artifact is not linked to a workflow run.")
    _require(artifact_run.get("id") == run_id, "Artifact belongs to another workflow run.")
    _require(artifact_run.get("head_sha") == source_sha, "Artifact source SHA does not match.")
    repository_id = run.get("repository", {}).get("id")
    _require(repository_id is not None, "Build run repository identity is unavailable.")
    _require(artifact_run.get("repository_id") == repository_id, "Artifact belongs to another repository.")
    _require(artifact_run.get("head_repository_id") == repository_id, "Artifact source belongs to another repository.")
    return digest, size


def validate_version_config(path: Path, expected_version: str, expected_build: str) -> None:
    values: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.lstrip().startswith("#") or "=" not in line:
            continue
        key, value = (part.strip() for part in line.split("=", 1))
        if key in {"MARKETING_VERSION", "CURRENT_PROJECT_VERSION"}:
            _require(key not in values, f"Version config repeats {key}.")
            values[key] = value
    _require(values.get("MARKETING_VERSION") == expected_version, "Requested version does not match the tested source.")
    _require(values.get("CURRENT_PROJECT_VERSION") == expected_build, "Requested build number does not match the tested source.")


def _parse_thin_macho(data: bytes) -> tuple[int, bool]:
    _require(len(data) >= 28, "Mach-O executable is truncated.")
    endian, is_64 = _THIN_MAGICS[data[:4]]
    header_size = 32 if is_64 else 28
    _require(len(data) >= header_size, "Mach-O header is truncated.")
    cpu_type, = struct.unpack_from(endian + "I", data, 4)
    ncmds, sizeofcmds = struct.unpack_from(endian + "II", data, 16)
    _require(ncmds <= 65_535, "Mach-O load-command count is unreasonable.")
    _require(sizeofcmds <= MAX_LOAD_COMMANDS_SIZE, "Mach-O load-command area is too large.")
    end = header_size + sizeofcmds
    _require(end <= len(data), "Mach-O load-command area is truncated.")
    signed = False
    offset = header_size
    for _ in range(ncmds):
        _require(offset + 8 <= end, "Mach-O load command is truncated.")
        command, command_size = struct.unpack_from(endian + "II", data, offset)
        _require(command_size >= 8 and offset + command_size <= end, "Mach-O load command has an invalid size.")
        if command & 0x7FFFFFFF == 0x1D:
            signed = True
        offset += command_size
    _require(offset == end, "Mach-O load-command size does not match its header.")
    return cpu_type, signed


def inspect_macho(data: bytes) -> tuple[set[int], bool]:
    """Return CPU types and whether any Mach-O slice has LC_CODE_SIGNATURE."""
    _require(len(data) >= 4 and data[:4] in _MACHO_MAGICS, "Executable is not a recognized Mach-O file.")
    if data[:4] in _THIN_MAGICS:
        cpu_type, signed = _parse_thin_macho(data)
        return {cpu_type}, signed

    endian, is_64 = _FAT_MAGICS[data[:4]]
    _require(len(data) >= 8, "Universal Mach-O header is truncated.")
    nfat_arch, = struct.unpack_from(endian + "I", data, 4)
    _require(0 < nfat_arch <= 128, "Universal Mach-O architecture count is invalid.")
    entry_size = 32 if is_64 else 20
    table_end = 8 + nfat_arch * entry_size
    _require(table_end <= len(data), "Universal Mach-O architecture table is truncated.")
    cpu_types: set[int] = set()
    any_signed = False
    for index in range(nfat_arch):
        offset = 8 + index * entry_size
        if is_64:
            cpu_type, _subtype, slice_offset, slice_size, _align, _reserved = struct.unpack_from(
                endian + "IIQQII", data, offset
            )
        else:
            cpu_type, _subtype, slice_offset, slice_size, _align = struct.unpack_from(
                endian + "IIIII", data, offset
            )
        _require(slice_offset >= table_end and slice_size > 0, "Universal Mach-O slice bounds are invalid.")
        _require(slice_offset + slice_size <= len(data), "Universal Mach-O slice is truncated.")
        slice_data = data[slice_offset : slice_offset + slice_size]
        _require(slice_data[:4] in _THIN_MAGICS, "Universal Mach-O contains an invalid slice.")
        slice_cpu, signed = _parse_thin_macho(slice_data)
        _require(slice_cpu == cpu_type, "Universal Mach-O CPU metadata does not match its slice.")
        cpu_types.add(cpu_type)
        any_signed = any_signed or signed
    return cpu_types, any_signed


def _read_plist(archive: zipfile.ZipFile, info: zipfile.ZipInfo) -> dict[str, Any]:
    _require(info.file_size <= 4 * 1024 * 1024, f"Info.plist is too large: {info.filename}")
    try:
        result = plistlib.loads(archive.read(info))
    except (plistlib.InvalidFileException, ValueError) as exc:
        raise ValidationError(f"Could not parse {info.filename}.") from exc
    _require(isinstance(result, dict), f"{info.filename} is not a property-list dictionary.")
    return result


def _validate_bundle_info(
    archive: zipfile.ZipFile,
    by_name: dict[str, zipfile.ZipInfo],
    info_name: str,
    *,
    expected_bundle_id: str,
    expected_version: str,
    expected_build: str,
) -> str:
    _require(info_name in by_name, f"Required bundle Info.plist is missing: {info_name}")
    plist = _read_plist(archive, by_name[info_name])
    _require(plist.get("CFBundleIdentifier") == expected_bundle_id, f"Unexpected bundle identifier in {info_name}.")
    _require(plist.get("CFBundleShortVersionString") == expected_version, f"Unexpected marketing version in {info_name}.")
    _require(str(plist.get("CFBundleVersion", "")) == expected_build, f"Unexpected build number in {info_name}.")
    executable = plist.get("CFBundleExecutable")
    _require(
        isinstance(executable, str)
        and re.fullmatch(r"[A-Za-z0-9._-]+", executable) is not None,
        f"Bundle executable name is missing or unsafe in {info_name}.",
    )
    executable_name = str(PurePosixPath(info_name).parent / executable)
    _require(executable_name in by_name, f"Bundle executable is missing: {executable_name}")
    return executable_name


def validate_ipa(
    ipa_path: Path,
    *,
    expected_version: str,
    expected_build: str,
) -> str:
    """Validate IPA layout, bundle metadata, unsigned status, and arm64 slices."""
    try:
        with zipfile.ZipFile(ipa_path) as archive:
            infos = archive.infolist()
            _require(0 < len(infos) <= MAX_ZIP_ENTRIES, "IPA entry count is invalid.")
            names: dict[str, zipfile.ZipInfo] = {}
            for info in infos:
                _require(_is_safe_member_name(info.filename), f"Unsafe IPA member path: {info.filename!r}")
                _require(info.filename not in names, f"Duplicate IPA member: {info.filename}")
                _require(info.file_size <= MAX_ZIP_MEMBER_SIZE, f"IPA member is too large: {info.filename}")
                names[info.filename] = info
            _require(
                sum(info.file_size for info in infos) <= MAX_ZIP_TOTAL_SIZE,
                "IPA uncompressed size exceeds the allowed limit.",
            )
            bad_member = archive.testzip()
            _require(bad_member is None, f"IPA ZIP member failed CRC validation: {bad_member}")

            app_infos = [
                info
                for info in infos
                if not info.is_dir()
                and len(PurePosixPath(info.filename).parts) == 3
                and PurePosixPath(info.filename).parts[0] == "Payload"
                and PurePosixPath(info.filename).parts[1].endswith(".app")
                and PurePosixPath(info.filename).parts[2] == "Info.plist"
            ]
            _require(len(app_infos) == 1, "IPA must contain exactly one top-level app Info.plist.")
            app_info_name = app_infos[0].filename
            app_root = str(PurePosixPath(app_info_name).parent)
            app_executable = _validate_bundle_info(
                archive,
                names,
                app_info_name,
                expected_bundle_id=EXPECTED_BUNDLE_ID,
                expected_version=expected_version,
                expected_build=expected_build,
            )

            widget_info_name = f"{app_root}/PlugIns/DownloadsWidgetExtension.appex/Info.plist"
            widget_executable = _validate_bundle_info(
                archive,
                names,
                widget_info_name,
                expected_bundle_id=EXPECTED_WIDGET_BUNDLE_ID,
                expected_version=expected_version,
                expected_build=expected_build,
            )
            widget_root = str(PurePosixPath(widget_info_name).parent)
            unsigned_executables = {app_executable, widget_executable}
            unsigned_bundle_roots = {app_root, widget_root}

            macho_arches: dict[str, set[int]] = {}
            for info in infos:
                if info.is_dir():
                    continue
                path = PurePosixPath(info.filename)
                _require(path.parts[0] == "Payload", f"Unexpected IPA content outside Payload/: {info.filename}")
                is_top_level_bundle_signature = any(
                    info.filename == f"{bundle_root}/_CodeSignature/CodeResources"
                    or info.filename.startswith(f"{bundle_root}/_CodeSignature/")
                    for bundle_root in unsigned_bundle_roots
                )
                if is_top_level_bundle_signature or path.name == "embedded.mobileprovision":
                    raise ValidationError(f"IPA contains code-signing material: {info.filename}")
                with archive.open(info) as member:
                    prefix = member.read(4)
                if prefix not in _MACHO_MAGICS:
                    continue
                _require(info.file_size <= MAX_MACHO_SIZE, f"Mach-O executable is too large: {info.filename}")
                try:
                    cpu_types, signed = inspect_macho(archive.read(info))
                except (struct.error, OverflowError) as exc:
                    raise ValidationError(f"Could not safely inspect Mach-O executable {info.filename}.") from exc
                if info.filename in unsigned_executables:
                    _require(not signed, f"IPA app or widget executable is signed: {info.filename}")
                macho_arches[info.filename] = cpu_types
            _require(ARM64_CPU_TYPE in macho_arches.get(app_executable, set()), "Main app executable has no arm64 slice.")
            _require(ARM64_CPU_TYPE in macho_arches.get(widget_executable, set()), "Widget executable has no arm64 slice.")
            return app_info_name
    except zipfile.BadZipFile as exc:
        raise ValidationError("IPA is not a valid ZIP archive.") from exc


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return "sha256:" + digest.hexdigest()


def validate_artifact_archive(
    archive_path: Path,
    output_path: Path,
    *,
    expected_digest: str,
    expected_size: int,
    artifact_name: str,
    expected_version: str,
    expected_build: str,
) -> str:
    """Verify raw artifact bytes and extract its single validated IPA byte-for-byte."""
    _require(
        re.fullmatch(r"sha256:[0-9a-f]{64}", expected_digest) is not None,
        "GitHub artifact API digest is missing or invalid.",
    )
    _require(archive_path.stat().st_size == expected_size, "Downloaded artifact size does not match GitHub metadata.")
    _require(sha256_file(archive_path) == expected_digest, "Downloaded artifact ZIP SHA-256 does not match GitHub metadata.")
    _require(artifact_name == _artifact_name(expected_version, expected_build), "Artifact name does not match version and build.")
    expected_entry = artifact_name + ".ipa"
    output_path.parent.mkdir(parents=True, exist_ok=True)
    _require(not output_path.exists(), "IPA output path already exists.")

    temporary_path: Path | None = None
    try:
        with zipfile.ZipFile(archive_path) as outer:
            infos = outer.infolist()
            _require(len(infos) == 1 and not infos[0].is_dir(), "Artifact archive must contain exactly one IPA file.")
            entry = infos[0]
            _require(_is_safe_member_name(entry.filename), "Artifact archive contains an unsafe member path.")
            _require(entry.filename == expected_entry, "Artifact archive does not contain the exact expected IPA name.")
            _require(entry.file_size <= MAX_ZIP_MEMBER_SIZE, "IPA entry exceeds the allowed size.")
            _require((entry.external_attr >> 16) & 0o170000 != stat.S_IFLNK, "Artifact IPA entry must not be a symbolic link.")
            _require(entry.flag_bits & 0x1 == 0, "Encrypted artifact entries are not accepted.")
            bad_member = outer.testzip()
            _require(bad_member is None, f"Artifact ZIP member failed CRC validation: {bad_member}")

            descriptor, temp_name = tempfile.mkstemp(prefix=".validated-ipa-", dir=output_path.parent)
            os.close(descriptor)
            temporary_path = Path(temp_name)
            with outer.open(entry) as source, temporary_path.open("wb") as destination:
                shutil.copyfileobj(source, destination, length=1024 * 1024)
            _require(temporary_path.stat().st_size == entry.file_size, "Extracted IPA size does not match its archive entry.")
            validate_ipa(
                temporary_path,
                expected_version=expected_version,
                expected_build=expected_build,
            )
            ipa_digest = sha256_file(temporary_path)
            os.replace(temporary_path, output_path)
            temporary_path = None
            return ipa_digest
    except zipfile.BadZipFile as exc:
        raise ValidationError("Artifact is not a valid ZIP archive.") from exc
    finally:
        if temporary_path is not None:
            temporary_path.unlink(missing_ok=True)


def _read_json(path: Path) -> dict[str, Any]:
    value = json.loads(path.read_text(encoding="utf-8"))
    _require(isinstance(value, dict), f"Expected a JSON object in {path}.")
    return value


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)

    provenance = subparsers.add_parser("provenance")
    provenance.add_argument("--run-json", type=Path, required=True)
    provenance.add_argument("--artifact-json", type=Path, required=True)
    provenance.add_argument("--workflow-id", type=int, required=True)
    provenance.add_argument("--repository", required=True)
    provenance.add_argument("--run-id", type=int, required=True)
    provenance.add_argument("--artifact-id", type=int, required=True)
    provenance.add_argument("--artifact-name", required=True)
    provenance.add_argument("--source-sha", required=True)
    provenance.add_argument("--app-version", required=True)
    provenance.add_argument("--build-number", required=True)
    provenance.add_argument("--checkout-log", type=Path)

    version = subparsers.add_parser("version-config")
    version.add_argument("--path", type=Path, required=True)
    version.add_argument("--app-version", required=True)
    version.add_argument("--build-number", required=True)

    archive = subparsers.add_parser("archive")
    archive.add_argument("--archive", type=Path, required=True)
    archive.add_argument("--output", type=Path, required=True)
    archive.add_argument("--expected-digest", required=True)
    archive.add_argument("--expected-size", type=int, required=True)
    archive.add_argument("--artifact-name", required=True)
    archive.add_argument("--app-version", required=True)
    archive.add_argument("--build-number", required=True)

    args = parser.parse_args()
    try:
        if args.command == "provenance":
            digest, size = validate_provenance(
                _read_json(args.run_json),
                _read_json(args.artifact_json),
                workflow_id=args.workflow_id,
                repository=args.repository,
                run_id=args.run_id,
                artifact_id=args.artifact_id,
                artifact_name=args.artifact_name,
                source_sha=args.source_sha,
                app_version=args.app_version,
                build_number=args.build_number,
                checkout_log=args.checkout_log.read_text(encoding="utf-8", errors="replace") if args.checkout_log else None,
            )
            print(f"artifact_digest={digest}")
            print(f"artifact_size={size}")
        elif args.command == "version-config":
            validate_version_config(args.path, args.app_version, args.build_number)
        else:
            digest = validate_artifact_archive(
                args.archive,
                args.output,
                expected_digest=args.expected_digest,
                expected_size=args.expected_size,
                artifact_name=args.artifact_name,
                expected_version=args.app_version,
                expected_build=args.build_number,
            )
            print(f"ipa_sha256={digest}")
        return 0
    except (OSError, ValidationError, json.JSONDecodeError) as exc:
        parser.exit(1, f"release artifact validation failed: {exc}\n")


if __name__ == "__main__":
    raise SystemExit(main())
