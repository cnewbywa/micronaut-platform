-- The transactional outbox every service with events uses. Service migrations start at V1.
create table platform_outbox (
  id uuid primary key,
  aggregate_type text not null,
  aggregate_id uuid not null,
  event_type text not null,
  payload jsonb not null,
  created_at timestamptz not null,
  published_at timestamptz
);

create index platform_outbox_unpublished on platform_outbox (created_at) where published_at is null;
