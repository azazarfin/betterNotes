#!/usr/bin/env bash
set -euo pipefail

# Generates a permanent Android release signing keystore OUTSIDE the repository.
# IMPORTANT:
#   - Android requires EVERY future update to be signed with this exact same key.
#   - Back up the generated .jks file and passwords in a password manager.
#   - NEVER commit the .jks file or keystore.properties to Git.

KEYSTORE_DIR="${KEYSTORE_DIR:-$HOME/.betternotes-signing}"
KEYSTORE_PATH="${KEYSTORE_DIR}/betternotes-release.jks"
KEY_ALIAS="${KEY_ALIAS:-betternotes-release}"

if [ -f "$KEYSTORE_PATH" ]; then
  echo "Keystore already exists at: $KEYSTORE_PATH"
  echo "Refusing to overwrite an existing signing key (overwriting would break in-place app updates)."
  exit 1
fi

if ! command -v keytool >/dev/null 2>&1; then
  echo "Error: keytool not found. Install JDK 17+ or add it to PATH."
  exit 1
fi

mkdir -p "$KEYSTORE_DIR"
chmod 700 "$KEYSTORE_DIR"

echo "Creating permanent BetterNotes release keystore at: $KEYSTORE_PATH"
echo "Choose a strong password and store it safely in your password manager."
echo

read -r -s -p "Keystore password (min 12 chars recommended): " STORE_PASS
echo
read -r -s -p "Confirm keystore password: " STORE_PASS_CONFIRM
echo
if [ "$STORE_PASS" != "$STORE_PASS_CONFIRM" ]; then
  echo "Error: Passwords do not match."
  exit 1
fi
if [ "${#STORE_PASS}" -lt 8 ]; then
  echo "Error: Password must be at least 8 characters."
  exit 1
fi

read -r -p "Signer name / CN [BetterNotes]: " SIGNER_CN
SIGNER_CN="${SIGNER_CN:-BetterNotes}"

keytool -genkeypair \
  -v \
  -storetype PKCS12 \
  -keystore "$KEYSTORE_PATH" \
  -alias "$KEY_ALIAS" \
  -keyalg RSA \
  -keysize 4096 \
  -sigalg SHA256withRSA \
  -validity 10000 \
  -storepass "$STORE_PASS" \
  -keypass "$STORE_PASS" \
  -dname "CN=${SIGNER_CN}, O=BetterNotes"

chmod 600 "$KEYSTORE_PATH"

SHA256_FP=$(keytool -list -v -keystore "$KEYSTORE_PATH" -alias "$KEY_ALIAS" -storepass "$STORE_PASS" \
  | awk -F': ' '/SHA256:/ {gsub(/:/, "", $2); print tolower($2); exit}')

echo
echo "====================================================================="
echo "Release keystore generated safely OUTSIDE the Git repository!"
echo "Path: $KEYSTORE_PATH"
echo "Alias: $KEY_ALIAS"
echo "SHA-256 Certificate Fingerprint (pin this for signing continuity):"
echo "  $SHA256_FP"
echo "====================================================================="
echo
echo "Add these 4 Repository Secrets in GitHub (Settings -> Secrets and variables -> Actions):"
echo "  1. ANDROID_KEYSTORE_BASE64   -> output of: base64 -w 0 \"$KEYSTORE_PATH\""
echo "  2. ANDROID_KEYSTORE_PASSWORD -> (the password you just entered)"
echo "  3. ANDROID_KEY_ALIAS         -> $KEY_ALIAS"
echo "  4. ANDROID_KEY_PASSWORD      -> (the password you just entered)"
echo
echo "Recommended Repository Variables (Settings -> Secrets and variables -> Actions -> Variables):"
echo "  1. ANDROID_SIGNING_CERT_SHA256 -> $SHA256_FP"
echo "     (CI will refuse to publish if a build is ever signed with a different key!)"
echo "  2. BETTERNOTES_SYNC_URL        -> https://your-sync-domain.example"
echo "     (Or add it as a Repository Secret if you prefer to keep the domain private.)"
echo
read -r -p "Also write gitignored keystore.properties in this repo for local signed builds? [y/N]: " WRITE_LOCAL
if [[ "$WRITE_LOCAL" =~ ^[Yy]$ ]]; then
  REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
  cat > "$REPO_ROOT/keystore.properties" <<EOF
storeFile=$KEYSTORE_PATH
storePassword=$STORE_PASS
keyAlias=$KEY_ALIAS
keyPassword=$STORE_PASS
EOF
  chmod 600 "$REPO_ROOT/keystore.properties"
  echo "Wrote gitignored $REPO_ROOT/keystore.properties (chmod 600)."
fi
