#!/usr/bin/env bash
# Only ciphertext goes to Actions. Gradle verifies task inputs on every build.
set -euo pipefail

: "${IOS_GRADLE_CACHE_KEY:?Missing Gradle cache key}"
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/build-cache-1"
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
    gpg "${gpg_args[@]}" --output "$scratch/tasks.tar" --decrypt "$archive" 3<<<"$passphrase"
    mkdir -p "$cache"
    tar -xf "$scratch/tasks.tar" -C "$cache"
    ;;
  save)
    # The entries already use Gradle's compression. Exclude locks and cleanup metadata.
    test -d "$cache"
    tar -cf - --exclude='*.lock' --exclude='gc.properties' -C "$cache" . |
      gpg "${gpg_args[@]}" --compress-algo none --cipher-algo AES256 --symmetric \
        --output "$scratch/tasks.gpg" 3<<<"$passphrase"
    mv "$scratch/tasks.gpg" "$archive"
    ;;
  *) exit 2 ;;
esac
