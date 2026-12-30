-- BetterNotes Zero-Knowledge End-to-End Encrypted Supabase Schema
-- Run this SQL in your Supabase Dashboard -> SQL Editor.
-- The server ONLY stores AES-256-GCM ciphertext; your notes can only be decrypted on-device
-- using your account password or saved Recovery Key.

create table if not exists public.user_vaults (
  user_id uuid primary key references auth.users(id) on delete cascade,
  kdf_salt text not null,
  kdf_iterations integer not null default 310000,
  encrypted_vault_key text not null,
  vault_key_iv text not null,
  recovery_encrypted_vault_key text not null,
  recovery_key_iv text not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.encrypted_notes (
  id text not null,
  user_id uuid not null references auth.users(id) on delete cascade,
  ciphertext text not null,
  iv text not null,
  sync_version bigint not null default 1,
  is_deleted boolean not null default false,
  updated_at bigint not null,
  server_updated_at bigint not null,
  primary key (id, user_id)
);

create table if not exists public.encrypted_folders (
  id text not null,
  user_id uuid not null references auth.users(id) on delete cascade,
  ciphertext text not null,
  iv text not null,
  sync_version bigint not null default 1,
  is_deleted boolean not null default false,
  updated_at bigint not null,
  server_updated_at bigint not null,
  primary key (id, user_id)
);

create index if not exists idx_encrypted_notes_user_server_updated
  on public.encrypted_notes (user_id, server_updated_at);

create index if not exists idx_encrypted_folders_user_server_updated
  on public.encrypted_folders (user_id, server_updated_at);

-- Strict Row Level Security (RLS): each authenticated account can only access its own ciphertext.
alter table public.user_vaults enable row level security;
alter table public.encrypted_notes enable row level security;
alter table public.encrypted_folders enable row level security;

create policy "Users manage own vault"
  on public.user_vaults
  for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

create policy "Users manage own encrypted notes"
  on public.encrypted_notes
  for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

create policy "Users manage own encrypted folders"
  on public.encrypted_folders
  for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

-- Server-side Last-Write-Wins (LWW) guard: prevent stale offline edits from overwriting newer rows.
create or replace function public.betternotes_enforce_lww()
returns trigger as $$
begin
  if new.updated_at < old.updated_at then
    return null;
  end if;
  return new;
end;
$$ language plpgsql;

drop trigger if exists trg_encrypted_notes_lww on public.encrypted_notes;
create trigger trg_encrypted_notes_lww
  before update on public.encrypted_notes
  for each row execute function public.betternotes_enforce_lww();

drop trigger if exists trg_encrypted_folders_lww on public.encrypted_folders;
create trigger trg_encrypted_folders_lww
  before update on public.encrypted_folders
  for each row execute function public.betternotes_enforce_lww();
