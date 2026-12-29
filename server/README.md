# BetterNotes Zero-Knowledge Sync Server

A lightweight, self-hosted sync server for **BetterNotes**. Every note and folder is encrypted on your Android phone with **AES-256-GCM** using your private vault key before it ever leaves the device. The server only stores ciphertext.

## Run locally (Node 22+, zero npm dependencies)

```bash
cd server
PORT=8787 npm start
```

Verify health:
```bash
curl -sf http://127.0.0.1:8787/api/health
```

## Run with Docker / Podman

```bash
cd server
docker compose up -d --build
```

## Reverse Proxy & TLS (Production)

Run the sync server bound to loopback (`HOST=127.0.0.1 PORT=8787`) behind Caddy or Nginx with HTTPS (Let's Encrypt). Example Caddyfile snippet:

```caddyfile
notes.yourdomain.com {
    reverse_proxy 127.0.0.1:8787
}
```

## Automated Encrypted Backups

`backup.sh` creates safe online SQLite snapshots (`VACUUM INTO`) compressed with `gzip` and prunes snapshots older than `KEEP_DAYS` (default `14`). Because notes are client-side AES-256-GCM ciphertext, backup files contain zero plaintext.

```bash
chmod +x backup.sh
DATA_DIR=./data KEEP_DAYS=14 ./backup.sh
```
