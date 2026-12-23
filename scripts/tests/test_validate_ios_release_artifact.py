from __future__ import annotations

import hashlib
import plistlib
import struct
import sys
import tempfile
import unittest
import zipfile
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))

from scripts import validate_ios_release_artifact as validator


SOURCE_SHA = "f00b32e5074b6a558f6408959a774f9a99d9d4c7"
APP_VERSION = "1.1.0-beta.10"
BUILD_NUMBER = "237"
ARTIFACT_NAME = f"NuvioPlusIptv-{APP_VERSION}-b{BUILD_NUMBER}-release-ios-arm64-unsigned"
ARTIFACT_DIGEST = "sha256:" + "a" * 64


def make_macho(cpu_type: int = validator.ARM64_CPU_TYPE, *, signed: bool = False) -> bytes:
    commands = struct.pack("<IIII", 0x1D, 16, 0, 0) if signed else b""
    header = struct.pack(
        "<IiiIIIII",
        0xFEEDFACF,
        cpu_type,
        0,
        2,
        1 if signed else 0,
        len(commands),
        0,
        0,
    )
    return header + commands


def write_plist(archive: zipfile.ZipFile, name: str, bundle_id: str, executable: str) -> None:
    archive.writestr(
        name,
        plistlib.dumps(
            {
                "CFBundleIdentifier": bundle_id,
                "CFBundleShortVersionString": APP_VERSION,
                "CFBundleVersion": BUILD_NUMBER,
                "CFBundleExecutable": executable,
            },
            fmt=plistlib.FMT_BINARY,
        ),
    )


def make_ipa(path: Path, *, app_cpu: int = validator.ARM64_CPU_TYPE, signed: bool = False, signed_framework: bool = False, wrong_bundle: bool = False, traversal: bool = False) -> bytes:
    app_root = "Payload/Nuvio.app"
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_STORED) as archive:
        write_plist(
            archive,
            f"{app_root}/Info.plist",
            "com.example.wrong" if wrong_bundle else validator.EXPECTED_BUNDLE_ID,
            "Nuvio",
        )
        archive.writestr(f"{app_root}/Nuvio", make_macho(app_cpu, signed=signed))
        widget_root = f"{app_root}/PlugIns/DownloadsWidgetExtension.appex"
        write_plist(
            archive,
            f"{widget_root}/Info.plist",
            validator.EXPECTED_WIDGET_BUNDLE_ID,
            "DownloadsWidgetExtension",
        )
        archive.writestr(f"{widget_root}/DownloadsWidgetExtension", make_macho())
        if signed_framework:
            archive.writestr(
                f"{app_root}/Frameworks/Vendor.framework/Vendor",
                make_macho(signed=True),
            )
        if traversal:
            archive.writestr("Payload/Nuvio.app/../../escape", b"bad")
    return path.read_bytes()


def make_outer(path: Path, ipa_bytes: bytes, *, extra_file: bool = False) -> None:
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_STORED) as archive:
        archive.writestr(ARTIFACT_NAME + ".ipa", ipa_bytes)
        if extra_file:
            archive.writestr("README.txt", b"unexpected")


class ProvenanceTests(unittest.TestCase):
    def setUp(self) -> None:
        self.now = datetime(2026, 12, 23, tzinfo=timezone.utc)
        self.run = {
            "id": 51312257366,
            "workflow_id": 438522607,
            "path": ".github/workflows/build-ios-ipa.yml",
            "event": "workflow_dispatch",
            "status": "completed",
            "conclusion": "success",
            "head_sha": SOURCE_SHA,
            "name": f"Build unsigned iOS IPA from {SOURCE_SHA} (Release)",
            "repository": {"id": 1480890066, "full_name": "CoreyHayward/NuvioPlusIPTV-IOS"},
            "head_repository": {"full_name": "CoreyHayward/NuvioPlusIPTV-IOS"},
            "referenced_workflows": [
                {
                    "path": f"CoreyHayward/NuvioPlusIPTV-IOS/.github/workflows/ios-build-ipa.yml@{SOURCE_SHA}",
                    "sha": SOURCE_SHA,
                }
            ],
        }
        self.artifact = {
            "id": 17655251790,
            "name": ARTIFACT_NAME,
            "expired": False,
            "expires_at": "2030-01-01T00:00:00Z",
            "digest": "sha256:" + "b" * 64,
            "size_in_bytes": 1234,
            "workflow_run": {
                "id": 51312257366,
                "head_sha": SOURCE_SHA,
                "repository_id": 1480890066,
                "head_repository_id": 1480890066,
            },
        }

    def validate(self, run: dict | None = None, artifact: dict | None = None, checkout_log: str | None = None) -> tuple[str, int]:
        return validator.validate_provenance(
            run or self.run,
            artifact or self.artifact,
            workflow_id=438522607,
            repository="CoreyHayward/NuvioPlusIPTV-IOS",
            run_id=51312257366,
            artifact_id=17655251790,
            artifact_name=ARTIFACT_NAME,
            source_sha=SOURCE_SHA,
            app_version=APP_VERSION,
            build_number=BUILD_NUMBER,
            now=self.now,
            checkout_log=checkout_log,
        )

    def test_accepts_exact_successful_release_run_and_unexpired_artifact(self) -> None:
        digest, size = self.validate()
        self.assertEqual(digest, self.artifact["digest"])
        self.assertEqual(size, 1234)

    def test_branch_release_requires_verified_checkout_sha(self) -> None:
        branch = "fix/ios-livetv-sports-refresh"
        run = dict(self.run, head_branch=branch, name=f"Build unsigned iOS IPA from {branch} (Release)")
        log = "2026-12-23T17:35:06.5242650Z [command]/opt/homebrew/bin/git log -1 --format=%H\n"
        log += f"2026-12-23T17:35:06.5323970Z {SOURCE_SHA}\n"
        self.assertEqual(self.validate(run=run, checkout_log=log)[1], 1234)
        for bad in (None, log.replace(SOURCE_SHA, "a" * 40), log + log):
            with self.assertRaises(validator.ValidationError):
                self.validate(run=run, checkout_log=bad)
        with self.assertRaises(validator.ValidationError):
            self.validate(run=dict(run, name=f"Build unsigned iOS IPA from {branch} (Debug)"), checkout_log=log)

    def test_rejects_non_release_or_failed_run(self) -> None:
        run = dict(self.run, name=f"Build unsigned iOS IPA from {SOURCE_SHA} (Debug)")
        with self.assertRaises(validator.ValidationError):
            self.validate(run=run)
        run = dict(self.run, conclusion="failure")
        with self.assertRaises(validator.ValidationError):
            self.validate(run=run)

    def test_rejects_artifact_from_another_repository_or_run(self) -> None:
        artifact = dict(self.artifact, workflow_run={**self.artifact["workflow_run"], "id": 1})
        with self.assertRaises(validator.ValidationError):
            self.validate(artifact=artifact)
        artifact = dict(self.artifact, workflow_run={**self.artifact["workflow_run"], "head_repository_id": 2})
        with self.assertRaises(validator.ValidationError):
            self.validate(artifact=artifact)

    def test_rejects_missing_digest_and_expired_artifact(self) -> None:
        artifact = dict(self.artifact, digest=None)
        with self.assertRaises(validator.ValidationError):
            self.validate(artifact=artifact)
        artifact = dict(self.artifact, expires_at="2020-01-01T00:00:00Z")
        with self.assertRaises(validator.ValidationError):
            self.validate(artifact=artifact)


class ArchiveTests(unittest.TestCase):
    def validate_fixture(self, *, app_cpu: int = validator.ARM64_CPU_TYPE, signed: bool = False, signed_framework: bool = False, wrong_bundle: bool = False, traversal: bool = False, extra_file: bool = False) -> tuple[bytes, Path, Path]:
        temp_dir = tempfile.TemporaryDirectory()
        self.addCleanup(temp_dir.cleanup)
        directory = Path(temp_dir.name)
        ipa_path = directory / "input.ipa"
        ipa_bytes = make_ipa(ipa_path, app_cpu=app_cpu, signed=signed, signed_framework=signed_framework, wrong_bundle=wrong_bundle, traversal=traversal)
        outer_path = directory / "artifact.zip"
        make_outer(outer_path, ipa_bytes, extra_file=extra_file)
        output_path = directory / "release-assets" / "Nuvio-full-unsigned-arm64.ipa"
        return ipa_bytes, output_path, outer_path

    def run_validation(self, ipa_bytes: bytes, output_path: Path, outer_path: Path, *, expected_version: str = APP_VERSION) -> str:
        return validator.validate_artifact_archive(
            outer_path,
            output_path,
            expected_digest="sha256:" + hashlib.sha256(outer_path.read_bytes()).hexdigest(),
            expected_size=outer_path.stat().st_size,
            artifact_name=ARTIFACT_NAME if expected_version == APP_VERSION else f"NuvioPlusIptv-{expected_version}-b{BUILD_NUMBER}-release-ios-arm64-unsigned",
            expected_version=expected_version,
            expected_build=BUILD_NUMBER,
        )

    def test_valid_artifact_preserves_ipa_bytes(self) -> None:
        ipa_bytes, output, outer = self.validate_fixture()
        ipa_digest = self.run_validation(ipa_bytes, output, outer)
        self.assertEqual(output.read_bytes(), ipa_bytes)
        self.assertEqual(ipa_digest, "sha256:" + hashlib.sha256(ipa_bytes).hexdigest())

    def test_allows_signed_prebuilt_framework_when_app_and_widget_are_unsigned(self) -> None:
        ipa_bytes, output, outer = self.validate_fixture(signed_framework=True)
        self.run_validation(ipa_bytes, output, outer)
        self.assertEqual(output.read_bytes(), ipa_bytes)

    def test_rejects_raw_zip_digest_mismatch(self) -> None:
        ipa_bytes, output, outer = self.validate_fixture()
        with self.assertRaisesRegex(validator.ValidationError, "SHA-256"):
            validator.validate_artifact_archive(
                outer,
                output,
                expected_digest="sha256:" + "0" * 64,
                expected_size=outer.stat().st_size,
                artifact_name=ARTIFACT_NAME,
                expected_version=APP_VERSION,
                expected_build=BUILD_NUMBER,
            )

    def test_rejects_extra_outer_artifact_file(self) -> None:
        ipa_bytes, output, outer = self.validate_fixture(extra_file=True)
        with self.assertRaisesRegex(validator.ValidationError, "exactly one IPA"):
            self.run_validation(ipa_bytes, output, outer)

    def test_rejects_wrong_bundle_version_or_build(self) -> None:
        temp_dir = tempfile.TemporaryDirectory()
        self.addCleanup(temp_dir.cleanup)
        directory = Path(temp_dir.name)
        ipa_path = directory / "input.ipa"
        make_ipa(ipa_path)
        with self.assertRaisesRegex(validator.ValidationError, "version"):
            validator.validate_ipa(ipa_path, expected_version="1.1.0-beta.11", expected_build=BUILD_NUMBER)

        ipa_path = directory / "wrong-bundle.ipa"
        wrong = make_ipa(ipa_path, wrong_bundle=True)
        outer_path = directory / "wrong-bundle.zip"
        make_outer(outer_path, wrong)
        with self.assertRaisesRegex(validator.ValidationError, "bundle identifier"):
            validator.validate_artifact_archive(
                outer_path,
                directory / "wrong-output.ipa",
                expected_digest="sha256:" + hashlib.sha256(outer_path.read_bytes()).hexdigest(),
                expected_size=outer_path.stat().st_size,
                artifact_name=ARTIFACT_NAME,
                expected_version=APP_VERSION,
                expected_build=BUILD_NUMBER,
            )

    def test_rejects_signed_or_non_arm64_executables(self) -> None:
        ipa_bytes, output, outer = self.validate_fixture(signed=True)
        with self.assertRaisesRegex(validator.ValidationError, "executable is signed"):
            self.run_validation(ipa_bytes, output, outer)

        ipa_bytes, output, outer = self.validate_fixture(app_cpu=0x01000007)
        with self.assertRaisesRegex(validator.ValidationError, "arm64"):
            self.run_validation(ipa_bytes, output, outer)

    def test_rejects_unsafe_inner_paths(self) -> None:
        ipa_bytes, output, outer = self.validate_fixture(traversal=True)
        with self.assertRaisesRegex(validator.ValidationError, "Unsafe IPA member path"):
            self.run_validation(ipa_bytes, output, outer)


class VersionConfigTests(unittest.TestCase):
    def test_checks_version_and_build_from_tested_source(self) -> None:
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "Version.xcconfig"
            path.write_text("MARKETING_VERSION = 1.1.0-beta.10\nCURRENT_PROJECT_VERSION = 237\n")
            validator.validate_version_config(path, APP_VERSION, BUILD_NUMBER)
            with self.assertRaisesRegex(validator.ValidationError, "build number"):
                validator.validate_version_config(path, APP_VERSION, "238")


if __name__ == "__main__":
    unittest.main()
