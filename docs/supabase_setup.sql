-- Human Agency V2 — Supabase Multi-Device Sync Setup
-- Run this once in your Supabase project's SQL Editor (Dashboard -> SQL Editor -> New query).
-- Uses Supabase Auth + Row Level Security (RLS) so only your account can read/write your snapshot.

create table if not exists public.human_agency_snapshots (
    owner_id uuid primary key references auth.users (id) on delete cascade,
    schema_version integer not null,
    payload_sha256 text not null,
    source_device text not null,
    exported_at_utc text not null,
    snapshot_json text not null,
    updated_at timestamptz not null default now()
);

alter table public.human_agency_snapshots enable row level security;

drop policy if exists "Users manage own snapshot" on public.human_agency_snapshots;

create policy "Users manage own snapshot"
    on public.human_agency_snapshots
    for all
    using (auth.uid() = owner_id)
    with check (auth.uid() = owner_id);

-- Optional: After running this script:
-- 1. Enable Email/Password provider in Authentication -> Providers -> Email.
-- 2. Create your single user account in Authentication -> Users -> Add user.
-- 3. Paste your Project URL, anon/public key, email, and password into Human Agency -> Settings -> Cloud Sync (Supabase).
