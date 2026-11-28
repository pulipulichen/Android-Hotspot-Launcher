#!/usr/bin/env bash
set -euo pipefail
umask 077

if [[ "$#" != 2 || ! -s "$1" ]]; then
    echo "Usage: $0 /path/to/existing/upload.p12 KEY_ALIAS" >&2
    exit 2
fi

repo=pulipulichen/Android-Hotspot-Launcher
read -rsp 'Keystore password: ' store_password
printf '\n' >&2
read -rsp 'Key password (leave empty to reuse the keystore password): ' key_password
printf '\n' >&2
export HOTSPOT_SETUP_STORE_PASSWORD="$store_password"
keytool -list -keystore "$1" -storepass:env HOTSPOT_SETUP_STORE_PASSWORD -alias "$2" >/dev/null
base64 -w 0 "$1" | gh secret set SIGNING_KEYSTORE_BASE64 --repo "$repo"
printf '%s' "$store_password" | gh secret set SIGNING_STORE_PASSWORD --repo "$repo"
printf '%s' "${key_password:-$store_password}" | gh secret set SIGNING_KEY_PASSWORD --repo "$repo"
printf '%s' "$2" | gh secret set SIGNING_KEY_ALIAS --repo "$repo"
