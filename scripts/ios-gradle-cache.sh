#!/usr/bin/env bash
# Only ciphertext goes to Actions. Gradle verifies task inputs on every build.
set -euo pipefail

: "${IOS_GRADLE_CACHE_KEY:?Missing Gradle cache key}"
archive="$RUNNER_TEMP/ios-gradle-tasks.gpg"
scratch=$(mktemp -d "$RUNNER_TEMP/ios-cache.XXXXXXXX")
trap 'rm -rf "$scratch"' EXIT

# Keep the passphrase out of process arguments and the agent's key cache.
passphrase=$IOS_GRADLE_CACHE_KEY
unset IOS_GRADLE_CACHE_KEY
gpg_args=(--no-options --homedir "$scratch" --batch --pinentry-mode loopback --no-symkey-cache --passphrase-fd 3)

case "$1" in
  restore)
    # Authenticate the entire archive before extracting any files.
    gpg "${gpg_args[@]}" --status-fd 4 --output "$scratch/tasks.tar.gz" --decrypt "$archive" \
      3<<<"$passphrase" 4>"$scratch/status"
    grep -qxF '[GNUPG:] DECRYPTION_OKAY' "$scratch/status"
    tar -xzf "$scratch/tasks.tar.gz"
    ;;
  save)
    # Kotlin disables Gradle build caching for frameworks because they can
    # contain symlinks. Preserve the original files plus Gradle's input and
    # output snapshots so its normal UP-TO-DATE checks can run on a fresh Mac.
    tar -cf - --exclude='*.lock' .gradle/*/executionHistory \
      composeApp/build/classes/kotlin/iosArm64 \
      composeApp/build/bin/iosArm64/releaseFramework |
      gzip -1 |
      gpg "${gpg_args[@]}" --compress-algo none --cipher-algo AES256 --symmetric \
        --output "$scratch/tasks.gpg" 3<<<"$passphrase"
    mv "$scratch/tasks.gpg" "$archive"
    ;;
  *) exit 2 ;;
esac
