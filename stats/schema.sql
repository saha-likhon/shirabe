-- Shirabe stats schema (Cloudflare D1 / SQLite).
-- Privacy: anonymous install IDs and song-play events only.
-- No IP addresses, names, or email addresses are stored.
-- All timestamps are epoch milliseconds; `day` is the UTC calendar
-- day (YYYY-MM-DD) of `started_at`, precomputed for daily aggregation.

CREATE TABLE IF NOT EXISTS installs (
  install_id      TEXT PRIMARY KEY,
  first_seen      INTEGER NOT NULL,
  last_seen       INTEGER NOT NULL,
  app_version     TEXT NOT NULL DEFAULT '',
  android_version TEXT NOT NULL DEFAULT '',
  country         TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS events (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  install_id   TEXT NOT NULL,
  song_id      TEXT NOT NULL DEFAULT '',
  title        TEXT NOT NULL DEFAULT '',
  artist       TEXT NOT NULL DEFAULT '',
  started_at   INTEGER NOT NULL,
  listened_sec INTEGER NOT NULL,
  day          TEXT NOT NULL
);

-- Running aggregate per (song_id, title, artist), updated on ingest so
-- top-songs / top-artists queries never scan the full events table.
CREATE TABLE IF NOT EXISTS song_plays (
  song_id       TEXT NOT NULL DEFAULT '',
  title         TEXT NOT NULL DEFAULT '',
  artist        TEXT NOT NULL DEFAULT '',
  plays         INTEGER NOT NULL DEFAULT 0,
  listening_sec INTEGER NOT NULL DEFAULT 0,
  last_played   INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (song_id, title, artist)
);

-- Fixed-window rate-limit counters: one row per install per UTC hour.
-- Old rows are pruned opportunistically by the Worker on ingest.
CREATE TABLE IF NOT EXISTS rate_limits (
  install_id   TEXT NOT NULL,
  window_start INTEGER NOT NULL,
  count        INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (install_id, window_start)
);

CREATE INDEX IF NOT EXISTS idx_events_day ON events (day);
CREATE INDEX IF NOT EXISTS idx_events_install_started ON events (install_id, started_at);
CREATE INDEX IF NOT EXISTS idx_events_song ON events (song_id);
CREATE INDEX IF NOT EXISTS idx_installs_last_seen ON installs (last_seen);
CREATE INDEX IF NOT EXISTS idx_song_plays_plays ON song_plays (plays DESC, listening_sec DESC);
CREATE INDEX IF NOT EXISTS idx_rate_limits_window ON rate_limits (window_start);
