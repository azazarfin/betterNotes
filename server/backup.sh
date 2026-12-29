#!/usr/bin/env bash
set -euo pipefail
# Safe online SQLite backup for BetterNotes zero-knowledge encrypted vault.
# Because every note is already AES-256-GCM ciphertext, backup files contain zero plaintext.

DATA_DIR="${DATA_DIR:-$(dirname "$0")/data}"
BACKUP_DIR="${BACKUP_DIR:-$DATA_DIR/backups}"
DB_FILE="$DATA_DIR/betternotes_vault.sqlite"
KEEP_DAYS="${KEEP_DAYS:-14}"

mkdir -p "$BACKUP_DIR"
if [ ! -f "$DB_FILE" ]; then
  echo "No database found at $DB_FILE yet."
  exit 0
fi

STAMP=$(date +"%Y%m%d_%H%M%S")
OUT="$BACKUP_DIR/betternotes_vault_${STAMP}.sqlite"

node -e "
import('node:sqlite').then(({ DatabaseSync }) => {
  const db = new DatabaseSync(process.argv[1]);
  db.exec(\`VACUUM INTO '\${process.argv[2].replace(/'/g, \"''\")}'\`);
  db.close();
});
" "$DB_FILE" "$OUT"

gzip -f "$OUT"
find "$BACKUP_DIR" -name "betternotes_vault_*.sqlite.gz" -mtime +"$KEEP_DAYS" -delete
echo "Encrypted vault backed up to ${OUT}.gz"
