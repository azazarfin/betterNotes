# Supabase Zero-Knowledge Setup for BetterNotes

BetterNotes supports Supabase as a drop-in encrypted sync backend alongside the built-in self-hosted server.

## Steps

1. Create a free project at [supabase.com](https://supabase.com).
2. Open **SQL Editor** in your Supabase Dashboard and run `schema.sql` from this folder.
3. In **Authentication -> Providers -> Email**, enable Email/Password signups (you can turn off email confirmation for faster testing).
4. In the BetterNotes Android app, open **Settings -> Cloud Sync Backend**, switch to **Supabase**, and enter your **Project URL** and **Anon Key**.

All notes remain end-to-end encrypted on your device with AES-256-GCM before upload — even database admins with full Postgres access cannot read them.
