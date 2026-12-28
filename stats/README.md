# Shirabe Stats

Anonymous usage-stats backend for Shirabe: a Cloudflare Worker (JS, module
syntax) backed by a D1 database. The app posts play events; an admin
dashboard shows totals, a 30-day graph, top songs/artists, and country /
app-version breakdowns.

## Privacy

- Anonymous only: a random per-install ID, a random per-event UUID
  (idempotency key), app/Android version, country code (from the
  phone locale), and song play events (song ID — `local` for device
  songs — title and artist including device songs, exact start
  timestamp, seconds listened).
- No IP addresses, names, or email addresses are read, logged, or stored
  anywhere in this code.
- The summary API and dashboard are protected by an admin password kept as
  a Worker secret (never in this repo). The dashboard keeps the password
  only in the browser's `sessionStorage`.

## API

Day boundaries are **UTC** everywhere (daily series, "today" counters,
rate-limit window).

### `GET /`

Health check → `{ "ok": true, "service": "shirabe-stats" }`

### `POST /v1/events`

```json
{
  "installId": "3f9a1c2e-....-............",
  "appVersion": "1.1.0",
  "androidVersion": "14",
  "country": "BD",
  "events": [
    {
      "eventUuid": "9b1d...-....-............",
      "songId": "abc123",
      "title": "Song title",
      "artist": "Artist",
      "startedAt": 1767000000000,
      "listenedSec": 187
    }
  ]
}
```

- `installId`: 8–64 chars, `[A-Za-z0-9_-]` (UUID-shaped IDs fit).
- `events`: 1–200 per request. Each event is validated on its own —
  invalid events are dropped, valid ones in the same batch are accepted.
  `listenedSec` must be an integer 0–86400; `startedAt` (epoch ms) must be
  within the last 90 days and at most 1 day in the future, otherwise that
  event is rejected (not clamped). `title`/`artist` are truncated to 200
  chars, `songId` to 100.
- `eventUuid`: optional idempotency key (8–64 chars,
  `[A-Za-z0-9_-]`). Retried batches with the same UUIDs insert
  nothing twice: `events.event_uuid` has a partial unique index,
  ingest uses `INSERT OR IGNORE`, and the `song_plays` aggregate is
  maintained by an `AFTER INSERT` trigger so ignored rows never
  double-count. Duplicates inside one batch are dropped too. The
  Worker lazily applies this migration (column/index/trigger) on
  first ingest, so redeploying the Worker upgrades the live D1.
- Rate limit: max 30 requests per `installId` per UTC hour (D1 counter
  table, shared across Worker isolates). Over the limit → `429`.
- Response: `{ "ok": true, "accepted": N }` where `N` is the number of
  events actually inserted (retries of known UUIDs count as 0).

### `GET /api/summary`

Requires `Authorization: Bearer <ADMIN_PASSWORD>`. Returns `401` for a
missing/wrong password and `503` if the secret is not configured.

```json
{
  "totalUsers": 0,
  "activeToday": 0,
  "playsToday": 0,
  "totalPlays": 0,
  "totalListeningSec": 0,
  "daily": [{ "day": "YYYY-MM-DD", "users": 0, "plays": 0, "listeningSec": 0 }],
  "topSongs": [{ "songId": "", "title": "", "artist": "", "plays": 0, "listeningSec": 0 }],
  "topArtists": [{ "artist": "", "plays": 0, "listeningSec": 0 }],
  "countries": [{ "country": "BD", "users": 0 }],
  "versions": [{ "version": "1.1.0", "users": 0 }]
}
```

`daily` always has 30 entries (last 30 UTC days, zero-filled).
`activeToday`/`playsToday` count events whose start day is today (UTC).
`topSongs`/`topArtists` are the top 20 by plays.

### `GET /admin`

Single self-contained HTML dashboard (no external CDN/fonts). Prompts for
the admin password, fetches `/api/summary`, and renders stat cards, an
inline-SVG daily bar chart (plays + users), and top songs/artists,
country, and version tables. All API data is rendered with `textContent`
(XSS-safe).

## Deploy

From this `stats/` directory, with [Wrangler](https://developers.cloudflare.com/workers/wrangler/)
installed and logged in (`wrangler login`):

```sh
# 1. Create the D1 database, then paste the printed database_id into
#    wrangler.toml (replacing REPLACE_ME).
wrangler d1 create shirabe-stats

# 2. Apply the schema to the remote database.
wrangler d1 execute shirabe-stats --remote --file=schema.sql

# 3. Set the admin password as a secret (you will be prompted; the value
#    is never written to a file).
wrangler secret put ADMIN_PASSWORD

# 4. Deploy the Worker.
wrangler deploy
```

Then open `https://shirabe-stats.<your-subdomain>.workers.dev/admin` and
enter the admin password. Point the app's stats endpoint at
`https://shirabe-stats.<your-subdomain>.workers.dev/v1/events`.

For local development, `wrangler dev` works with a local D1 instance:
apply the schema with `wrangler d1 execute shirabe-stats --local --file=schema.sql`
and put a throwaway `ADMIN_PASSWORD` in a local `.dev.vars` file (do not
commit it).

## Files

- `src/index.js` — the Worker, including the dashboard HTML.
- `schema.sql` — D1 tables: `installs`, `events`, `song_plays` (running
  per-song aggregate), `rate_limits`, plus indexes.
- `wrangler.toml` — Worker config; D1 binding `DB`.
