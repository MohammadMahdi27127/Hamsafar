#!/usr/bin/env sh
# Deterministic acquisition of the Hamsafar voice assets.
#
# Reads scripts/voice-assets/voice-assets.lock, downloads every artifact from
# its pinned URL, and verifies the recorded SHA-256 before the file is used by
# Gradle. Downloads are atomic (a .part file is renamed only after the hash
# matches), so an interrupted run can never leave a half-written AAR behind.
#
# Usage:
#   scripts/voice-assets/fetch-voice-assets.sh [--root DIR] [--scope required|full] [--name NAME]
#
#   --scope required (default)  fetch only what compilation and unit tests need
#   --scope full                additionally fetch the model assets for a full APK
#   --name NAME                 fetch a single artifact by its lock-file name
#
# Exit codes: 0 = every requested artifact is present and verified, 1 = failure.
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)
LOCK="$SCRIPT_DIR/voice-assets.lock"
SCOPE="required"
ONLY_NAME=""

while [ $# -gt 0 ]; do
    case "$1" in
        --root) ROOT=$2; shift 2 ;;
        --scope) SCOPE=$2; shift 2 ;;
        --name) ONLY_NAME=$2; shift 2 ;;
        -h|--help)
            sed -n '2,20p' "$0"
            exit 0
            ;;
        *) echo "unknown argument: $1" >&2; exit 2 ;;
    esac
done

if [ ! -f "$LOCK" ]; then
    echo "lock file not found: $LOCK" >&2
    exit 1
fi

if command -v sha256sum >/dev/null 2>&1; then
    hash_of() { sha256sum "$1" | awk '{print $1}'; }
elif command -v shasum >/dev/null 2>&1; then
    hash_of() { shasum -a 256 "$1" | awk '{print $1}'; }
else
    echo "no SHA-256 tool found (need sha256sum or shasum)" >&2
    exit 1
fi

if command -v curl >/dev/null 2>&1; then
    download() { curl -fL --retry 3 --retry-delay 2 --connect-timeout 20 -o "$2" "$1"; }
elif command -v wget >/dev/null 2>&1; then
    download() { wget -q --tries=3 --timeout=30 -O "$2" "$1"; }
else
    echo "no downloader found (need curl or wget)" >&2
    exit 1
fi

CACHE_DIR=$(mktemp -d 2>/dev/null || printf '%s' "${TMPDIR:-/tmp}/hamsafar-voice-assets-$$")
mkdir -p "$CACHE_DIR"
cleanup() { rm -rf "$CACHE_DIR"; }
trap cleanup EXIT HUP INT TERM

fetched=0
verified=0
skipped=0
failed=0

while IFS='|' read -r name url sha target scope; do
    case "$name" in ''|'#'*) continue ;; esac
    [ -n "$name" ] || continue
    if [ -n "$ONLY_NAME" ] && [ "$name" != "$ONLY_NAME" ]; then continue; fi
    if [ "$SCOPE" = "required" ] && [ "$scope" != "required" ]; then continue; fi

    url_base="${url%%#*}"
    member=""
    case "$url" in
        *"#"*) member="${url#*#}" ;;
    esac

    destination="$ROOT/$target"
    expected=$(printf '%s' "$sha" | tr 'A-Z' 'a-z')

    if [ -f "$destination" ]; then
        actual=$(hash_of "$destination")
        if [ "$actual" = "$expected" ]; then
            echo "ok       $name (already present, hash verified)"
            verified=$((verified + 1))
            continue
        fi
        echo "refresh  $name (hash mismatch, re-downloading)" >&2
    fi

    mkdir -p "$(dirname -- "$destination")"
    part="$destination.part"
    rm -f "$part"
    echo "fetch    $name"
    if [ -n "$member" ]; then
        archive_key=$(printf '%s' "$url_base" | cksum | awk '{print $1}')
        archive="$CACHE_DIR/archive-$archive_key.tar.bz2"
        if [ ! -f "$archive" ]; then
            if ! download "$url_base" "$archive"; then
                echo "FAILED   $name (download error)" >&2
                rm -f "$archive" "$part"
                failed=$((failed + 1))
                continue
            fi
        fi
        if ! tar -xjf "$archive" -O "$member" > "$part" 2>/dev/null; then
            echo "FAILED   $name (archive member extraction error)" >&2
            rm -f "$part"
            failed=$((failed + 1))
            continue
        fi
    elif ! download "$url" "$part"; then
        echo "FAILED   $name (download error)" >&2
        rm -f "$part"
        failed=$((failed + 1))
        continue
    fi
    actual=$(hash_of "$part")
    if [ "$actual" != "$expected" ]; then
        echo "FAILED   $name (sha256 mismatch: expected $expected, got $actual)" >&2
        rm -f "$part"
        failed=$((failed + 1))
        continue
    fi
    mv -f "$part" "$destination"
    fetched=$((fetched + 1))
    verified=$((verified + 1))
    echo "ok       $name (downloaded, hash verified)"
done < "$LOCK"

echo "voice assets: scope=$SCOPE verified=$verified downloaded=$fetched skipped=$skipped failed=$failed"

if [ "$failed" -ne 0 ]; then
    echo "voice asset preparation failed; refusing to continue with unverified assets" >&2
    exit 1
fi

if [ "$verified" -eq 0 ]; then
    echo "no artifacts matched the requested selection" >&2
    exit 1
fi

exit 0
