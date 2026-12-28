-- Shirabe stats schema (Cloudflare D1 / SQLite).
-- Privacy: anonymous install IDs and song-play events only. Events
-- include a random per-event UUID (idempotency), song ID ("local"
-- for device songs), title/artist (including device songs), the
-- exact start timestamp, and listened seconds.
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
  day          TEXT NOT NULL,
  event_uuid   TEXT
);

-- Idempotency: one row per client event UUID. Partial, so legacy
-- rows without a UUID never collide.
CREATE UNIQUE INDEX IF NOT EXISTS idx_events_event_uuid
  ON events (event_uuid)
  WHERE event_uuid IS NOT NULL AND event_uuid <> '';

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

-- song_plays is maintained by this trigger (not by the Worker), so
-- INSERT OR IGNORE retries cannot double-count the aggregate.
CREATE TRIGGER IF NOT EXISTS trg_events_song_plays
AFTER INSERT ON events BEGIN
  INSERT INTO song_plays
    (song_id, title, artist, plays, listening_sec, last_played)
  VALUES (NEW.song_id, NEW.title, NEW.artist, 1,
          NEW.listened_sec, NEW.started_at)
  ON CONFLICT (song_id, title, artist) DO UPDATE SET
    plays = plays + 1,
    listening_sec = listening_sec + excluded.listening_sec,
    last_played = MAX(last_played, excluded.last_played);
END;

CREATE INDEX IF NOT EXISTS idx_events_day ON events (day);
CREATE INDEX IF NOT EXISTS idx_events_install_started ON events (install_id, started_at);
CREATE INDEX IF NOT EXISTS idx_events_song ON events (song_id);
CREATE INDEX IF NOT EXISTS idx_installs_last_seen ON installs (last_seen);
CREATE INDEX IF NOT EXISTS idx_song_plays_plays ON song_plays (plays DESC, listening_sec DESC);
CREATE INDEX IF NOT EXISTS idx_rate_limits_window ON rate_limits (window_start);
