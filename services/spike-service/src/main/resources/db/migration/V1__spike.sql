CREATE TABLE IF NOT EXISTS spike_event (
  id uuid PRIMARY KEY,
  payload jsonb NOT NULL
);
