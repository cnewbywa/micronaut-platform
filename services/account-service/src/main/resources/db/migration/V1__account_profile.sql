create table account_profile (
  id uuid primary key,
  subject uuid not null unique,
  handle text not null,
  display_name text not null,
  bio text,
  language text not null check (language in ('en', 'fi', 'sv')),
  time_zone text not null,
  visibility text not null check (visibility in ('public', 'private')),
  status text not null,
  created_at timestamptz not null,
  updated_at timestamptz not null
);

create unique index account_profile_handle on account_profile (lower(handle));
