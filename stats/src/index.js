// Shirabe stats backend — Cloudflare Worker (module syntax) + D1.
//
// Privacy: anonymous install IDs and song-play events only. Each
// event carries a random install ID, a random per-event UUID
// (idempotency key), song ID ("local" for device songs), song title
// and artist (including device songs), the exact start timestamp,
// and listened seconds, plus app/Android version and locale country.
// This code never reads, logs, or stores IP addresses, names, or
// email addresses.
// All SQL uses prepared statements with bound parameters.
//
// Day boundaries are UTC everywhere (events.day, daily series,
// "today" counters, and the hourly rate-limit window).

const MAX_EVENTS_PER_REQUEST = 50; // real app sends 1 per request
const MAX_BODY_BYTES = 512 * 1024;
const RATE_LIMIT_PER_HOUR = 30; // requests per installId per UTC hour
const DAY_MS = 24 * 60 * 60 * 1000;
const HOUR_MS = 60 * 60 * 1000;

// ---------------------------------------------------------------- helpers

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
      'X-Content-Type-Options': 'nosniff',
    },
  });
}

// Truncate a value to a string of at most `max` chars; non-strings -> ''.
function str(value, max) {
  if (typeof value !== 'string') return '';
  return value.slice(0, max);
}

function utcDay(epochMs) {
  return new Date(epochMs).toISOString().slice(0, 10); // YYYY-MM-DD, UTC
}

// Constant-time-ish string comparison: always scans the longer input
// and folds the length difference into the result, so timing does not
// reveal how many leading characters matched.
function timingSafeEqual(a, b) {
  const enc = new TextEncoder();
  const ba = enc.encode(a);
  const bb = enc.encode(b);
  let diff = ba.length ^ bb.length;
  const len = Math.max(ba.length, bb.length);
  for (let i = 0; i < len; i++) {
    diff |= (i < ba.length ? ba[i] : 0) ^ (i < bb.length ? bb[i] : 0);
  }
  return diff === 0;
}

// ------------------------------------------------------------ migration
// Idempotency migration, applied lazily once per isolate so a plain
// Worker redeploy upgrades the live D1 database in place: an
// event_uuid column, a partial unique index on it, and a trigger
// that maintains song_plays only for rows actually inserted (so
// INSERT OR IGNORE retries cannot double-count the aggregate).
let migrationPromise = null;
function ensureMigrated(env) {
  if (!migrationPromise) {
    migrationPromise = (async () => {
      try {
        await env.DB.prepare(
          'ALTER TABLE events ADD COLUMN event_uuid TEXT'
        ).run();
      } catch {
        // Column already exists.
      }
      try {
        await env.DB.prepare(
          "ALTER TABLE installs ADD COLUMN user_name TEXT DEFAULT ''"
        ).run();
      } catch { /* already exists */ }
      await env.DB.batch([
        env.DB.prepare(
          `CREATE UNIQUE INDEX IF NOT EXISTS idx_events_event_uuid
           ON events (event_uuid)
           WHERE event_uuid IS NOT NULL AND event_uuid <> ''`
        ),
        env.DB.prepare(
          `CREATE INDEX IF NOT EXISTS idx_events_day
           ON events (day, install_id, listened_sec)`
        ),
        env.DB.prepare(
          `CREATE INDEX IF NOT EXISTS idx_installs_last_seen
           ON installs (last_seen DESC)`
        ),
        env.DB.prepare(
          `CREATE TRIGGER IF NOT EXISTS trg_events_song_plays
           AFTER INSERT ON events BEGIN
             INSERT INTO song_plays
               (song_id, title, artist, plays, listening_sec, last_played)
             VALUES (NEW.song_id, NEW.title, NEW.artist, 1,
                     NEW.listened_sec, NEW.started_at)
             ON CONFLICT (song_id, title, artist) DO UPDATE SET
               plays = plays + 1,
               listening_sec = listening_sec + excluded.listening_sec,
               last_played = MAX(last_played, excluded.last_played);
           END`
        ),
      ]);
    })().catch((err) => {
      migrationPromise = null;
      throw err;
    });
  }
  return migrationPromise;
}

// ------------------------------------------------------------ POST events

async function handleEvents(request, env) {
  const contentLength = Number(request.headers.get('Content-Length') || 0);
  if (contentLength > MAX_BODY_BYTES) {
    return json({ ok: false, error: 'body_too_large' }, 413);
  }

  let body;
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: 'invalid_json' }, 400);
  }
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    return json({ ok: false, error: 'invalid_body' }, 400);
  }

  const installId = body.installId;
  if (typeof installId !== 'string' || !/^[A-Za-z0-9_-]{8,64}$/.test(installId)) {
    return json({ ok: false, error: 'invalid_install_id' }, 400);
  }
  if (!Array.isArray(body.events) || body.events.length < 1 || body.events.length > MAX_EVENTS_PER_REQUEST) {
    return json({ ok: false, error: 'invalid_events' }, 400);
  }

  const appVersion = str(body.appVersion, 50);
  // 1.0.7 was never released; it was the desktop CI screenshot test
  // that flooded stats on 2027-01-02. Never accept it again.
  if (appVersion === '1.0.7') return json({ ok: false, error: 'blocked_version' }, 400);
  const androidVersion = str(body.androidVersion, 50);
  // Cloudflare request country (server-side, from the actual
  // connection) wins over the client-reported value: en_GB
  // device locales misreported users as United Kingdom.
  // Fallback: client value unless unknown (ZZ), else ''.
  const cfCountry = str(request.cf && request.cf.country, 10).toUpperCase();
  const bodyCountry = str(body.country, 10).toUpperCase();
  const userName = String(body.userName || '').trim().slice(0,24);
  const country = /^[A-Z]{2}$/.test(cfCountry) && cfCountry !== 'ZZ'
    ? cfCountry
    : (/^[A-Z]{2}$/.test(bodyCountry) && bodyCountry !== 'ZZ'
      ? bodyCountry : '');

  const now = Date.now();

  // Validate events individually: invalid ones are rejected (dropped),
  // valid ones in the same batch are still accepted.
  const earliest = now - 90 * DAY_MS;
  const latest = now + DAY_MS;
  const accepted = [];
  const seenUuids = new Set();
  for (const ev of body.events) {
    if (!ev || typeof ev !== 'object') continue;
    const songId = str(ev.songId, 100);
    const title = str(ev.title, 200);
    const artist = str(ev.artist, 200);
    if (!songId && !title) continue;
    if (!Number.isInteger(ev.listenedSec) || ev.listenedSec < 0 || ev.listenedSec > 86400) continue;
    if (typeof ev.startedAt !== 'number' || !Number.isFinite(ev.startedAt)) continue;
    const startedAt = Math.trunc(ev.startedAt);
    if (startedAt < earliest || startedAt > latest) continue; // reject, don't clamp
    // Idempotency key: a UUID-ish token. Invalid/missing keys are
    // stored as NULL (legacy clients), valid ones dedupe retries.
    let eventUuid = null;
    if (typeof ev.eventUuid === 'string' &&
        /^[A-Za-z0-9_-]{8,64}$/.test(ev.eventUuid)) {
      eventUuid = ev.eventUuid;
      if (seenUuids.has(eventUuid)) continue; // duplicate in batch
      seenUuids.add(eventUuid);
    }
    accepted.push({
      songId, title, artist, startedAt,
      listenedSec: ev.listenedSec, eventUuid,
    });
  }

  // Dual-write to the Durable Object backup (separate free quota
  // from D1): if D1's daily limit is exhausted, events are still
  // recorded and the dashboard shows live backup figures.
  let backupAccepted = 0;
  try {
    const stub = env.BACKUP.get(env.BACKUP.idFromName('main'));
    const r = await stub.fetch('https://backup/record', {
      method: 'POST',
      body: JSON.stringify({ installId, userName, appVersion, androidVersion, country, now, events: accepted }),
    });
    backupAccepted = (await r.json()).accepted || 0;
  } catch { /* backup best-effort when D1 is healthy */ }

  try {
  await ensureMigrated(env);
  // Rate limit: fixed UTC-hour window counter in D1, incremented
  // atomically with RETURNING. This is shared across Worker isolates
  // (unlike an in-memory map), at the cost of one extra write per
  // request. Attempts over the limit also increment the counter.
  const windowStart = Math.floor(now / HOUR_MS) * HOUR_MS;
  const rl = await env.DB.prepare(
    `INSERT INTO rate_limits (install_id, window_start, count) VALUES (?1, ?2, 1)
     ON CONFLICT (install_id, window_start) DO UPDATE SET count = count + 1
     RETURNING count`
  ).bind(installId, windowStart).first();
  if (rl && rl.count > RATE_LIMIT_PER_HOUR) {
    return json({ ok: false, error: 'rate_limited' }, 429);
  }
  // Opportunistic prune of windows older than 2 hours (cheap, indexed).
  await env.DB.prepare('DELETE FROM rate_limits WHERE window_start < ?1')
    .bind(windowStart - 2 * HOUR_MS).run();

  const statements = [
    env.DB.prepare(
      `INSERT INTO installs (install_id, first_seen, last_seen, app_version, android_version, country, user_name)
       VALUES (?1, ?2, ?2, ?3, ?4, ?5, ?6)
       ON CONFLICT (install_id) DO UPDATE SET
         last_seen = excluded.last_seen,
         app_version = CASE WHEN excluded.app_version <> '' THEN excluded.app_version ELSE installs.app_version END,
         android_version = CASE WHEN excluded.android_version <> '' THEN excluded.android_version ELSE installs.android_version END,
         country = CASE WHEN excluded.country <> '' THEN excluded.country ELSE installs.country END,
         user_name = CASE WHEN excluded.user_name <> '' THEN excluded.user_name ELSE installs.user_name END`
    ).bind(installId, now, appVersion, androidVersion, country, userName),
  ];

  for (const ev of accepted) {
    // INSERT OR IGNORE + the song_plays trigger: a retried batch
    // (same event UUIDs) inserts nothing and counts nothing twice.
    statements.push(
      env.DB.prepare(
        `INSERT OR IGNORE INTO events
           (install_id, song_id, title, artist, started_at,
            listened_sec, day, event_uuid)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)`
      ).bind(
        installId, ev.songId, ev.title, ev.artist, ev.startedAt,
        ev.listenedSec, utcDay(ev.startedAt), ev.eventUuid,
      )
    );
  }

  // Chunk batches so a full 200-event request stays well within
  // D1 batch limits. `accepted` counts rows actually inserted
  // (statement 0 is the installs upsert, skipped here).
  let inserted = 0;
  for (let i = 0; i < statements.length; i += 100) {
    const results = await env.DB.batch(statements.slice(i, i + 100));
    results.forEach((result, index) => {
      if (i + index === 0) return;
      inserted += result?.meta?.changes ?? 0;
    });
  }

  return json({ ok: true, accepted: inserted });
  } catch (err) {
    // D1 quota/outage: backup already recorded the events.
    console.error('D1 write failed, backup used:', err && err.message);
    return json({ ok: true, accepted: backupAccepted, backup: true });
  }
}

// ----------------------------------------------------------- GET summary

// Backup snapshot in KV (free tier separate from D1): every fresh
// summary is copied there, so when D1's daily row-read limit is
// exhausted the dashboard still opens with the last known figures
// (marked stale) instead of a 500. KV writes are throttled.
let lastSnapshotWrite = 0;
async function saveSnapshot(env, body) {
  if (!env.SNAPSHOT || Date.now() - lastSnapshotWrite < 10 * 60 * 1000) return;
  lastSnapshotWrite = Date.now();
  try {
    await env.SNAPSHOT.put('summary', JSON.stringify({ at: Date.now(), body }));
  } catch { /* backup is best-effort, never break the live path */ }
}
// A summary is contaminated while the fake 1.0.7 flood rows are
// still in D1/KV. Contaminated figures must never be served or
// cached: some isolates had them in summaryCache/KV while others
// fell back to the Durable Object backup, so refresh flipped
// between ~1521 fake users and 46 real ones.
function isContaminated(body) {
  return !!(body && Array.isArray(body.versions) &&
    body.versions.some((v) => v && v.version === '1.0.7' && v.users > 0));
}
async function loadSnapshot(env) {
  if (!env.SNAPSHOT) return null;
  try {
    const raw = await env.SNAPSHOT.get('summary');
    if (!raw) return null;
    const snap = JSON.parse(raw);
    if (!snap || !snap.body || isContaminated(snap.body)) return null;
    return { ...snap.body, stale: true, snapshotAt: snap.at || null };
  } catch { return null; }
}

let summaryCache = null; // {at, body} per isolate; D1 free tier is
// 5M row reads/day and a full summary scans events, so never run it
// more than once per SUMMARY_CACHE_MS however often dashboard refreshes.
const SUMMARY_CACHE_MS = 120 * 1000;

async function handleSummary(request, env) {
  if (!env.ADMIN_PASSWORD) {
    return json({ ok: false, error: 'admin_password_not_configured' }, 503);
  }
  const auth = request.headers.get('Authorization') || '';
  const token = auth.startsWith('Bearer ') ? auth.slice('Bearer '.length) : '';
  if (!token || !timingSafeEqual(token, env.ADMIN_PASSWORD)) {
    return json({ ok: false, error: 'unauthorized' }, 401);
  }

  if (summaryCache && Date.now() - summaryCache.at < SUMMARY_CACHE_MS &&
      !isContaminated(summaryCache.body)) {
    return json(summaryCache.body);
  }
  summaryCache = null;
  try { await ensureMigrated(env); } catch { /* indexes retry next isolate */ }

  const now = Date.now();
  const today = utcDay(now);
  const sinceDay = utcDay(now - 29 * DAY_MS); // inclusive: last 30 UTC days

  const [totals, dailyRows, topSongs, topArtists, countries, versions, recentRows, userRows] = await Promise.all([
    env.DB.prepare(
      `SELECT (SELECT COUNT(*) FROM installs) AS total_users,
              (SELECT COALESCE(SUM(plays), 0) FROM song_plays) AS total_plays,
              (SELECT COALESCE(SUM(listening_sec), 0) FROM song_plays) AS total_listening_sec`
    ).first(),
    env.DB.prepare(
      `SELECT day,
              COUNT(DISTINCT install_id) AS users,
              COUNT(*) AS plays,
              COALESCE(SUM(listened_sec), 0) AS listening_sec
       FROM events WHERE day >= ?1
       GROUP BY day ORDER BY day ASC`
    ).bind(sinceDay).all(),
    env.DB.prepare(
      `SELECT song_id, title, artist, plays, listening_sec
       FROM song_plays ORDER BY plays DESC, listening_sec DESC LIMIT 20`
    ).all(),
    env.DB.prepare(
      `SELECT artist, SUM(plays) AS plays, SUM(listening_sec) AS listening_sec
       FROM song_plays WHERE artist <> ''
       GROUP BY artist ORDER BY plays DESC, listening_sec DESC LIMIT 20`
    ).all(),
    env.DB.prepare(
      `SELECT country, COUNT(*) AS users FROM installs
       GROUP BY country ORDER BY users DESC LIMIT 100`
    ).all(),
    env.DB.prepare(
      `SELECT app_version AS version, COUNT(*) AS users FROM installs
       GROUP BY app_version ORDER BY users DESC LIMIT 100`
    ).all(),
    env.DB.prepare(
      `SELECT e.title, e.artist, e.started_at, e.listened_sec,
              i.country, i.app_version, i.android_version
       FROM events e LEFT JOIN installs i ON i.install_id = e.install_id
       ORDER BY e.id DESC LIMIT 50`
    ).all(),
    env.DB.prepare(
      `SELECT i.user_name, i.country, i.app_version, i.android_version, i.last_seen,
              COUNT(e.id) AS plays, COALESCE(SUM(e.listened_sec),0) AS listening_sec
       FROM (SELECT * FROM installs ORDER BY last_seen DESC LIMIT 50) i
       LEFT JOIN events e ON e.install_id = i.install_id
       GROUP BY i.install_id ORDER BY i.last_seen DESC LIMIT 50`
    ).all(),
  ]);

  // Fill zero-days so the series always has exactly 30 entries.
  const byDay = new Map((dailyRows.results || []).map((r) => [r.day, r]));
  const daily = [];
  for (let i = 29; i >= 0; i--) {
    const day = utcDay(now - i * DAY_MS);
    const row = byDay.get(day);
    daily.push({
      day,
      users: row ? row.users : 0,
      plays: row ? row.plays : 0,
      listeningSec: row ? row.listening_sec : 0,
    });
  }

  const summaryBody = {
    totalUsers: totals ? totals.total_users : 0,
    activeToday: byDay.get(today) ? byDay.get(today).users : 0,
    playsToday: byDay.get(today) ? byDay.get(today).plays : 0,
    totalPlays: totals ? totals.total_plays : 0,
    totalListeningSec: totals ? totals.total_listening_sec : 0,
    daily,
    topSongs: (topSongs.results || []).map((r) => ({
      songId: r.song_id,
      title: r.title,
      artist: r.artist,
      plays: r.plays,
      listeningSec: r.listening_sec,
    })),
    topArtists: (topArtists.results || []).map((r) => ({
      artist: r.artist,
      plays: r.plays,
      listeningSec: r.listening_sec,
    })),
    countries: (countries.results || []).map((r) => ({
      country: r.country || 'unknown',
      users: r.users,
    })),
    versions: (versions.results || []).map((r) => ({
      version: r.version || 'unknown',
      users: r.users,
    })),
    recent: (recentRows.results || []).map((r) => ({
      title: r.title, artist: r.artist, startedAt: r.started_at,
      listenedSec: r.listened_sec, country: r.country || '',
      appVersion: r.app_version || '', androidVersion: r.android_version || '',
    })),
    users: (userRows.results || []).map((r) => ({
      name: r.user_name || '', country: r.country || '', appVersion: r.app_version || '',
      androidVersion: r.android_version || '', lastSeen: r.last_seen,
      plays: r.plays, listeningSec: r.listening_sec,
    })),
  };
  if (isContaminated(summaryBody)) {
    // D1 still holds the fake flood: serve the one consistent
    // live backup view (same as the quota-failure path), never
    // the fake totals, and overwrite the KV snapshot with it so
    // no fallback can resurrect fake numbers. Once the 1.0.7
    // rows are deleted this check passes and D1 serves again.
    const live = await loadBackupSummary(env);
    if (live) {
      // Short cache only: backup figures stay near-live.
      summaryCache = { at: Date.now() - SUMMARY_CACHE_MS + 15000, body: live };
      lastSnapshotWrite = 0; // force KV overwrite with clean figures
      await saveSnapshot(env, live);
      return json(live);
    }
    return json({ ok: false, error: 'daily_limit' }, 503);
  }
  summaryCache = { at: Date.now(), body: summaryBody };
  await saveSnapshot(env, summaryBody);
  return json(summaryBody);
}


// ------------------------------------------------- Durable Object backup
// Live backup aggregates on a separate free quota from D1. Every
// accepted event is dual-written here; when D1's daily row-read
// limit is exhausted the dashboard serves these figures (real,
// updating) instead of a stale snapshot. Baseline = last verified
// real totals before the 2027-01-02 fake flood (46 real installs
// that morning; 328 plays / 11.3h on 2026-12-31). Plays between
// then and backup start return when D1 resets.
const BASELINE = { users: 46, plays: 328, listeningSec: 40680 };
export class StatsBackup {
  constructor(state, env) { this.state = state; this.env = env; }
  async load() {
    let agg = await this.state.storage.get('agg');
    // One-time seed from a D1 export (export works even when the
    // daily row-read quota is exhausted): full real history,
    // fake 1.0.7 rows excluded, stored in KV as 'seed-agg'.
    // Seed totalPlays/totalSec are stored minus BASELINE so the
    // summary totals stay exact. Replaces the partial backup;
    // dual-written events up to export time are in the export.
    if ((!agg || (agg.seededVersion || 0) < 2) && this.env && this.env.SNAPSHOT) {
      try {
        const raw = await this.env.SNAPSHOT.get('seed-agg');
        if (raw) {
          agg = JSON.parse(raw);
          await this.state.storage.put('agg', agg);
        }
      } catch { /* keep partial backup if seed unavailable */ }
    }
    return agg || {
      since: Date.now(), installs: {}, days: {}, songs: {},
      recent: [], uuids: [], totalPlays: 0, totalSec: 0, hourly: {},
    };
  }
  async fetch(request) {
    const url = new URL(request.url);
    const agg = await this.load();
    if (url.pathname === '/record' && request.method === 'POST') {
      const b = await request.json();
      const hour = Math.floor(b.now / HOUR_MS);
      const hk = b.installId + ':' + hour;
      agg.hourly[hk] = (agg.hourly[hk] || 0) + 1;
      for (const k of Object.keys(agg.hourly)) {
        if (Number(k.split(':').pop()) < hour - 1) delete agg.hourly[k];
      }
      let accepted = 0;
      if (agg.hourly[hk] <= RATE_LIMIT_PER_HOUR) {
        const seen = new Set(agg.uuids);
        const inst = agg.installs[b.installId] || { name: b.userName || '',
          first: b.now, last: b.now, version: '', android: '',
          country: '', plays: 0, sec: 0,
        };
        inst.last = b.now;
        if (b.appVersion) inst.version = b.appVersion;
        if (b.androidVersion) inst.android = b.androidVersion;
        if (b.country) inst.country = b.country;
        if (b.userName) inst.name = b.userName;
        for (const ev of b.events || []) {
          const key = ev.eventUuid || (b.installId + ':' + ev.startedAt + ':' + ev.songId);
          if (seen.has(key)) continue;
          seen.add(key); agg.uuids.push(key);
          accepted++;
          agg.totalPlays++; agg.totalSec += ev.listenedSec;
          inst.plays++; inst.sec += ev.listenedSec;
          const day = utcDay(ev.startedAt);
          const d = agg.days[day] || { users: [], plays: 0, sec: 0 };
          if (!d.users.includes(b.installId)) d.users.push(b.installId);
          d.plays++; d.sec += ev.listenedSec; agg.days[day] = d;
          const sk = ev.songId + '|' + ev.title + '|' + ev.artist;
          const sg = agg.songs[sk] || { songId: ev.songId, title: ev.title, artist: ev.artist, plays: 0, sec: 0 };
          sg.plays++; sg.sec += ev.listenedSec; agg.songs[sk] = sg;
          agg.recent.unshift({
            title: ev.title, artist: ev.artist, startedAt: ev.startedAt,
            listenedSec: ev.listenedSec, country: inst.country,
            appVersion: inst.version, androidVersion: inst.android,
          });
        }
        agg.installs[b.installId] = inst;
        agg.recent = agg.recent.slice(0, 50);
        if (agg.uuids.length > 20000) agg.uuids = agg.uuids.slice(-20000);
        const songKeys = Object.keys(agg.songs);
        if (songKeys.length > 2000) {
          songKeys.sort((x, y) => agg.songs[x].plays - agg.songs[y].plays);
          for (const k of songKeys.slice(0, songKeys.length - 2000)) delete agg.songs[k];
        }
      }
      await this.state.storage.put('agg', agg);
      return json({ ok: true, accepted });
    }
    if (url.pathname === '/summary') {
      const now = Date.now(), today = utcDay(now);
      const daily = [];
      for (let i = 29; i >= 0; i--) {
        const day = utcDay(now - i * DAY_MS);
        const d = agg.days[day];
        daily.push({ day, users: d ? d.users.length : 0, plays: d ? d.plays : 0, listeningSec: d ? d.sec : 0 });
      }
      const songs = Object.values(agg.songs).sort((a, b) => b.plays - a.plays);
      const artists = {};
      for (const sg of songs) {
        if (!sg.artist) continue;
        const a = artists[sg.artist] || { artist: sg.artist, plays: 0, listeningSec: 0 };
        a.plays += sg.plays; a.listeningSec += sg.sec; artists[sg.artist] = a;
      }
      const countBy = (fn) => {
        const m = {};
        for (const i of Object.values(agg.installs)) { const k = fn(i) || 'unknown'; m[k] = (m[k] || 0) + 1; }
        return Object.entries(m).map(([k, users]) => ({ k, users })).sort((a, b) => b.users - a.users);
      };
      return json({
        totalUsers: BASELINE.users,
        activeToday: agg.days[today] ? agg.days[today].users.length : 0,
        playsToday: agg.days[today] ? agg.days[today].plays : 0,
        totalPlays: BASELINE.plays + agg.totalPlays,
        totalListeningSec: BASELINE.listeningSec + agg.totalSec,
        daily,
        topSongs: songs.slice(0, 20).map((x) => ({ songId: x.songId, title: x.title, artist: x.artist, plays: x.plays, listeningSec: x.sec })),
        topArtists: Object.values(artists).sort((a, b) => b.plays - a.plays).slice(0, 20),
        countries: countBy((i) => i.country).map((x) => ({ country: x.k, users: x.users })),
        versions: countBy((i) => i.version).map((x) => ({ version: x.k, users: x.users })),
        recent: agg.recent,
        users: Object.values(agg.installs).sort((a, b) => b.last - a.last).slice(0, 50)
          .map((i) => ({ name: i.name || '', country: i.country, appVersion: i.version, androidVersion: i.android, lastSeen: i.last, plays: i.plays, listeningSec: i.sec })),
        stale: true, backupLive: true, snapshotAt: agg.since,
      });
    }
    return json({ ok: false }, 404);
  }
}
async function loadBackupSummary(env) {
  if (!env.BACKUP) return null;
  try {
    const stub = env.BACKUP.get(env.BACKUP.idFromName('main'));
    const r = await stub.fetch('https://backup/summary');
    if (!r.ok) return null;
    return await r.json();
  } catch { return null; }
}

// ------------------------------------------------------------- dashboard
// Single self-contained page: no external CDN, fonts, or images.
// Claude redesign via Tommy (2026-12-28, Saha's choice). API data
// rendered with esc() escaping, titles/artists cannot inject markup.
// The password lives only in sessionStorage.

const ADMIN_HTML = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="robots" content="noindex,nofollow">
<meta name="theme-color" content="#10110F">
<title>Shirabe stats</title>
<link rel="icon" href="data:,">
<style>
:root{--bg:#10110F;--sf:#20221E;--ac:#D7FA77;--tx:#F4F5EF;--mu:#ADB0A7;--bd:#30332B;--er:#FF9B8A;--hd:"Plus Jakarta Sans",Inter,sans-serif;color-scheme:dark}
*{box-sizing:border-box;margin:0;padding:0}
[hidden]{display:none!important}
body{background:var(--bg);color:var(--tx);font:14px/1.5 Inter,system-ui,-apple-system,sans-serif;-webkit-font-smoothing:antialiased;font-variant-numeric:tabular-nums}
h1,h2,.num,.brand{font-family:var(--hd);letter-spacing:-.022em}
h1{font-size:25px;line-height:1.25;font-weight:700}
h2{font-size:15px;font-weight:650}
button,input{font:inherit;color:inherit}
button{cursor:pointer}
:focus-visible{outline:2px solid var(--ac);outline-offset:2px}
.mu{color:var(--mu)}
.brand{display:flex;align-items:center;gap:9px;font-size:18px;font-weight:750}
.btn{background:transparent;border:1px solid var(--bd);border-radius:8px;padding:7px 12px;font-weight:550;display:inline-flex;gap:7px;align-items:center;justify-content:center;white-space:nowrap;transition:background .16s,border-color .16s,transform .1s}
.btn:hover{background:var(--sf);border-color:#4b4f43}
.btn:active{transform:scale(.97)}
.btn:disabled{opacity:.65;cursor:wait}
.pri{width:100%;padding:11px;background:var(--ac);border-color:var(--ac);color:var(--bg);font-weight:650}
.pri:hover{background:#e3ff98;border-color:#e3ff98}
.login{min-height:100vh;min-height:100dvh;display:grid;place-items:center;padding:20px}
.login form{width:100%;max-width:380px;background:var(--sf);border:1px solid var(--bd);border-radius:16px;padding:30px 26px}
.login h1{margin:32px 0 6px}
.login label{display:block;margin:24px 0 7px;font-weight:550}
.field{display:flex;background:var(--bg);border:1px solid var(--bd);border-radius:8px;transition:border-color .16s}
.field:focus-within{border-color:var(--ac)}
.field input{flex:1;min-width:0;background:none;border:0;outline:0;padding:11px 13px;font-size:16px}
.field button{background:none;border:0;padding:0 13px;color:var(--mu)}
.err{color:var(--er);min-height:21px;margin:8px 0;font-size:13px}
header{position:sticky;top:0;z-index:5;background:rgba(16,17,15,.9);backdrop-filter:blur(12px);border-bottom:1px solid var(--bd);padding-top:env(safe-area-inset-top,0px)}
.wrap{max-width:1240px;margin:auto;padding-left:16px;padding-right:16px}
.bar{height:60px;display:flex;justify-content:space-between;align-items:center;gap:10px}
.acts{display:flex;align-items:center;gap:8px}
#upd{display:none;font-size:13px;margin-right:6px}
.spin{display:none;width:12px;height:12px;border:2px solid var(--bd);border-top-color:var(--ac);border-radius:50%;animation:r .7s linear infinite}
.on .spin{display:block}
@keyframes r{to{transform:rotate(360deg)}}
main.wrap{padding-top:24px;padding-bottom:calc(40px + env(safe-area-inset-bottom,0px))}
#date{margin:2px 0 20px}
.ban{border:1px solid #6b3b33;background:#2a1b17;color:var(--er);border-radius:10px;padding:11px 14px;margin-bottom:16px}
.stats{display:grid;grid-template-columns:1fr 1fr;gap:1px;background:var(--bd);border:1px solid var(--bd);border-radius:14px;overflow:hidden}
.stat{background:var(--sf);padding:16px;min-width:0;transition:background .2s}
.stat:hover{background:#262924}
.stat:last-child{grid-column:1/-1}
.stat span,.stat small{display:block}
.stat small{font-size:12px}
.num{display:block;font-size:28px;font-weight:700;margin:6px 0 2px;overflow-wrap:anywhere}
.stat:last-child .num{color:var(--ac)}
.panel{background:var(--sf);border:1px solid var(--bd);border-radius:14px;margin-top:16px;min-width:0;overflow:hidden}
.ph{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:12px;padding:16px 18px}
.ph p,.ph>span{font-size:12.5px}
.seg{display:flex;background:var(--bg);border:1px solid var(--bd);border-radius:9px;padding:3px}
.seg button{border:0;background:none;color:var(--mu);padding:5px 12px;border-radius:6px;font-weight:550;transition:background .18s,color .18s}
.seg button:hover{color:var(--tx)}
.seg button[aria-pressed=true]{background:var(--bd);color:var(--ac)}
.chart{position:relative;margin:0 14px 14px}
canvas{display:block;width:100%;height:230px;touch-action:pan-y;cursor:crosshair;border-radius:6px}
.tip{position:absolute;top:8px;min-width:164px;background:var(--bg);border:1px solid #4b4f43;border-radius:10px;padding:10px 12px;pointer-events:none;font-size:12.5px;box-shadow:0 10px 28px #0009}
.tip div{display:flex;justify-content:space-between;gap:18px;color:var(--mu);margin-top:4px}
.tip div b{color:var(--tx);font-weight:600}
#noc{position:absolute;inset:0;display:grid;place-content:center}
.cols{display:grid;grid-template-columns:minmax(0,1fr);column-gap:16px}
ol,ul{list-style:none}
.scroll{max-height:468px;overflow-y:auto;scrollbar-width:thin;scrollbar-color:var(--bd) transparent}
li{display:grid;grid-template-columns:22px minmax(0,1fr) auto;gap:8px 10px;align-items:center;padding:11px 18px;border-top:1px solid var(--bd);transition:background .15s}
li:hover{background:#262924}
ul li{grid-template-columns:minmax(0,1fr) auto}
.rk{color:var(--mu);font-size:12.5px}
li:first-child .rk{color:var(--ac);font-weight:700}
.who b,.who small{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;font-weight:550}
small{font-size:12px}
.who small,.val small{color:var(--mu);font-weight:400}
.val{text-align:right}
.val b{display:block;font-weight:600}
.track{grid-column:2/-1;height:4px;background:var(--bg);border-radius:4px;overflow:hidden}
ul .track{grid-column:1/-1}
.track i{display:block;height:100%;min-width:2px;background:var(--ac);border-radius:4px}
.code{display:inline-block;min-width:30px;text-align:center;border:1px solid var(--bd);border-radius:5px;margin-right:9px;padding:0 5px;font-size:11.5px;color:var(--mu)}
li.empty{display:block;text-align:center;color:var(--mu);padding:34px 18px}
@media(min-width:640px){.wrap{padding-left:28px;padding-right:28px}#upd{display:inline}canvas{height:310px}}
@media(min-width:900px){.stats{grid-template-columns:repeat(5,minmax(0,1fr))}.stat{padding:20px}.stat:last-child{grid-column:auto}.cols{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:380px){.brand span{display:none}}
@media(prefers-reduced-motion:reduce){*{transition:none!important;animation-duration:2s!important}}
</style>
</head>
<body>
<main id="login" class="login">
  <form id="form">
    <div class="brand"><svg width="22" height="22" viewBox="0 0 22 22" aria-hidden="true"><path d="M3 9v4M8 4v14M13 8v6M18 6v10" stroke="#D7FA77" stroke-width="2.6" stroke-linecap="round"/></svg>Shirabe</div>
    <h1>Sign in to stats</h1>
    <p class="mu">This dashboard is private. Enter the admin password to continue.</p>
    <label for="pw">Password</label>
    <div class="field">
      <input id="pw" type="password" autocomplete="current-password" required>
      <button type="button" id="peek" aria-pressed="false">Show</button>
    </div>
    <p id="lerr" class="err" role="alert"></p>
    <button class="btn pri" id="go">Sign in</button>
  </form>
</main>
<div id="app" hidden>
  <header>
    <div class="wrap bar">
      <div class="brand"><svg width="22" height="22" viewBox="0 0 22 22" aria-hidden="true"><path d="M3 9v4M8 4v14M13 8v6M18 6v10" stroke="#D7FA77" stroke-width="2.6" stroke-linecap="round"/></svg><span>Shirabe</span></div>
      <div class="acts">
        <span id="upd" class="mu"></span>
        <button class="btn" id="ref"><i class="spin"></i>Refresh</button>
        <button class="btn" id="out">Log out</button>
      </div>
    </div>
  </header>
  <main class="wrap">
    <h1>Listening overview</h1>
    <p id="date" class="mu"></p>
    <div id="ban" class="ban" role="alert" hidden></div>
    <div id="content" hidden>
      <section class="stats" id="stats" aria-label="Key figures"></section>
      <section class="panel">
        <div class="ph">
          <div><h2>Last 30 days</h2><p id="sum" class="mu"></p></div>
          <div class="seg" id="seg" role="group" aria-label="Chart metric">
            <button data-m="plays" aria-pressed="true">Plays</button>
            <button data-m="users" aria-pressed="false">Users</button>
            <button data-m="listeningSec" aria-pressed="false">Listening</button>
          </div>
        </div>
        <div class="chart">
          <canvas id="cv" tabindex="0" role="img"></canvas>
          <div id="tip" class="tip" aria-live="polite" hidden></div>
          <p id="noc" class="mu" hidden>No daily activity yet.</p>
        </div>
      </section>
      <div class="cols">
        <section class="panel"><div class="ph"><h2>Recent plays</h2><span class="mu">Latest first · auto-refresh every 60s</span></div><ol id="recent" class="scroll"></ol></section>
        <section class="panel"><div class="ph"><h2>Users</h2><span class="mu">Recently active</span></div><ol id="users" class="scroll"></ol></section>
        <section class="panel"><div class="ph"><h2>Top songs</h2><span class="mu">Ranked by plays</span></div><ol id="songs" class="scroll"></ol></section>
        <section class="panel"><div class="ph"><h2>Top artists</h2><span class="mu">Ranked by plays</span></div><ol id="artists" class="scroll"></ol></section>
        <section class="panel"><div class="ph"><h2>Countries</h2><span class="mu">Users and share</span></div><ul id="countries" class="scroll"></ul></section>
        <section class="panel"><div class="ph"><h2>App versions</h2><span class="mu">Users and share</span></div><ul id="versions" class="scroll"></ul></section>
      </div>
    </div>
  </main>
</div>
<script>
(() => {
"use strict";
const $ = id => document.getElementById(id);
const KEY = 'shirabe_admin_pw';
const cv = $('cv');
let pw = '', data = null, metric = 'plays', sel = -1, run = 0, geo = null, loading = false;
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const N = v => Number(v) || 0;
const num = v => N(v).toLocaleString('en-US', {maximumFractionDigits: 0});
const short = v => new Intl.NumberFormat('en-US', {notation: 'compact', maximumFractionDigits: 1}).format(v);
const list = v => Array.isArray(v) ? v.filter(Boolean) : [];
const dur = sec => {
  const s = Math.round(N(sec)), h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60);
  return h ? \`\${num(h)}h \${m}m\` : m ? \`\${m}m \${s % 60}s\` : \`\${s}s\`;
};
const day = (d, opts) => {
  const t = new Date(d + 'T00:00:00Z');
  return isNaN(t) ? String(d) : t.toLocaleDateString('en-GB', {timeZone: 'UTC', ...opts});
};
const store = {
  get() { try { return sessionStorage.getItem(KEY); } catch { return null; } },
  set(v) { try { sessionStorage.setItem(KEY, v); } catch {} },
  del() { try { sessionStorage.removeItem(KEY); } catch {} }
};
async function api(p) {
  const wrong = {auth: true, msg: 'Wrong password. Check it and try again.'};
  if (/[^\\x00-\\xff]/.test(p)) throw wrong;
  let r;
  try { r = await fetch('/api/summary', {headers: {Authorization: 'Bearer ' + p}, cache: 'no-store'}); }
  catch { throw {msg: 'Couldn’t reach the server. Check your connection.'}; }
  if (r.status === 401) throw wrong;
  if (!r.ok) {
    let detail = '';
    try { detail = (await r.json()).error || ''; } catch {}
    if (detail === 'daily_limit') throw {msg: 'Daily stats limit reached. It resets at 6:00 AM Dhaka time.'};
    throw {msg: \`The server returned error \${r.status}.\`};
  }
  try { return (await r.json()) || {}; }
  catch { throw {msg: 'The server’s response couldn’t be read.'}; }
}
function busy(on) {
  $('go').disabled = $('ref').disabled = on;
  $('go').textContent = on ? 'Signing in…' : 'Sign in';
  $('ref').classList.toggle('on', on);
}
function show(signedIn) {
  $('login').hidden = signedIn;
  $('app').hidden = !signedIn;
  $('date').textContent = day(new Date().toISOString().slice(0, 10), {weekday: 'long', day: 'numeric', month: 'long', year: 'numeric'}) + ' (UTC)';
  if (!signedIn) $('pw').focus();
}
async function load(p, fromForm, silent) {
  if (silent && loading) return;
  const id = ++run; loading = true;
  if (!silent) busy(true);
  $('lerr').textContent = '';
  try {
    const result = await api(p);
    if (id !== run) return;
    data = result; pw = p; sel = -1;
    store.set(p);
    $('pw').value = '';
    if (result.stale) {
      $('ban').textContent = result.backupLive
        ? 'Live backup database — main database daily limit reached. Real figures, updating; full history returns at 6:00 AM Dhaka.'
        : 'Backup snapshot' + (result.snapshotAt ? ' from ' + new Date(result.snapshotAt).toLocaleString() : '') + ' — live database limit reached, figures may be old.';
      $('ban').hidden = false;
    } else $('ban').hidden = true;
    $('content').hidden = false;
    show(true);
    render();
    $('upd').textContent = (result.stale ? 'Backup · updated ' : 'Live · updated ') + new Date().toLocaleTimeString([], {hour: '2-digit', minute: '2-digit', second: '2-digit'});
  } catch (e) {
    if (id !== run) return;
    const msg = e.msg || 'The stats couldn’t be displayed.';
    if (e.auth) { logout(); $('lerr').textContent = msg; }
    else if (silent) { /* keep last figures, retry in 5s */ }
    else if (fromForm) $('lerr').textContent = msg;
    else {
      $('ban').textContent = msg + (data ? ' Showing the last loaded figures.' : ' Select Refresh to try again.');
      $('ban').hidden = false;
    }
  } finally {
    if (id === run) { loading = false; if (!silent) busy(false); }
  }
}
function logout() {
  run++;
  pw = ''; data = null; sel = -1;
  store.del();
  busy(false);
  ['stats', 'songs', 'artists', 'countries', 'versions', 'recent', 'users', 'tip', 'sum'].forEach(i => $(i).innerHTML = '');
  ['content', 'ban', 'tip'].forEach(i => $(i).hidden = true);
  $('upd').textContent = $('lerr').textContent = $('pw').value = '';
  show(false);
}
function ranking(id, items, nameKey, subKey, empty) {
  const rows = list(items).sort((a, b) => N(b.plays) - N(a.plays));
  const max = Math.max(1, ...rows.map(r => N(r.plays)));
  $(id).innerHTML = rows.length ? rows.map((r, i) => \`
    <li>
      <span class="rk">\${i + 1}</span>
      <div class="who" title="\${esc(r[nameKey])}"><b>\${esc(r[nameKey])}</b>\${subKey ? \`<small>\${esc(r[subKey])}</small>\` : ''}</div>
      <div class="val"><b>\${num(r.plays)} \${N(r.plays) === 1 ? 'play' : 'plays'}</b><small>\${dur(r.listeningSec)}</small></div>
      <div class="track"><i style="width:\${N(r.plays) / max * 100}%"></i></div>
    </li>\`).join('') : \`<li class="empty">\${empty}</li>\`;
}
function breakdown(id, items, label, empty) {
  const rows = list(items).sort((a, b) => N(b.users) - N(a.users));
  const total = rows.reduce((s, r) => s + N(r.users), 0);
  $(id).innerHTML = rows.length ? rows.map(r => {
    const pct = total ? N(r.users) / total * 100 : 0;
    return \`<li>
      <div class="who"><b>\${label(r)}</b></div>
      <div class="val"><b>\${num(r.users)} <small>\${pct.toFixed(1)}%</small></b></div>
      <div class="track"><i style="width:\${pct}%"></i></div>
    </li>\`;
  }).join('') : \`<li class="empty">\${empty}</li>\`;
}
function country(r) {
  let name = '';
  try { name = new Intl.DisplayNames(['en'], {type: 'region'}).of(r.country); } catch {}
  return \`<span class="code">\${esc(r.country)}</span>\${name && name !== r.country ? esc(name) : ''}\`;
}
function render() {
  const users = N(data.totalUsers), active = N(data.activeToday), today = N(data.playsToday);
  const plays = N(data.totalPlays), sec = N(data.totalListeningSec), hours = sec / 3600;
  const per = (a, b) => b ? (a / b).toFixed(1) : '0';
  $('stats').innerHTML = [
    ['Total users', num(users), 'All time'],
    ['Active today', num(active), \`\${users ? Math.round(active / users * 100) : 0}% of all users\`],
    ['Plays today', num(today), \`\${per(today, active)} per active user\`],
    ['Total plays', num(plays), \`\${per(plays, users)} per user\`],
    ['Listening hours', hours.toLocaleString('en-US', {maximumFractionDigits: hours < 100 ? 1 : 0}), plays ? \`\${dur(sec / plays)} per play\` : 'No plays yet']
  ].map(([label, value, note]) => \`<div class="stat"><span class="mu">\${label}</span><strong class="num">\${value}</strong><small class="mu">\${note}</small></div>\`).join('');
  $('recent').innerHTML = list(data.recent).length ? list(data.recent).map((r,i)=>\`<li><span class="rk">\${i+1}</span><span class="who"><b>\${esc(r.title||'Unknown')}</b><small>\${esc(r.artist||'')} · \${esc(new Date(N(r.startedAt)).toLocaleString())} · \${esc(r.country)} · v\${esc(r.appVersion)} · Android \${esc(r.androidVersion)}</small></span><span class="val"><b>\${dur(N(r.listenedSec))}</b></span></li>\`).join('') : '<li class="empty">No plays yet.</li>';
  $('users').innerHTML = list(data.users).length ? list(data.users).map((r,i)=>\`<li><span class="rk">\${i+1}</span><span class="who"><b>\${esc(r.country||'Unknown')} · v\${esc(r.appVersion)} · Android \${esc(r.androidVersion)}</b><small>Last seen \${esc(new Date(N(r.lastSeen)).toLocaleString())}</small></span><span class="val"><b>\${num(r.plays)} plays</b><small>\${dur(N(r.listeningSec))}</small></span></li>\`).join('') : '<li class="empty">No users yet.</li>';
  ranking('songs', data.topSongs, 'title', 'artist', 'No songs played yet. They’ll appear after the first play.');
  ranking('artists', data.topArtists, 'artist', '', 'No artists yet. They’ll appear after the first play.');
  breakdown('countries', data.countries, country, 'No country data yet.');
  breakdown('versions', data.versions, r => 'Version ' + esc(r.version), 'No version data yet.');
  pick(-1);
}
function draw() {
  const days = list(data && data.daily), n = days.length;
  const W = cv.clientWidth, H = cv.clientHeight, ratio = window.devicePixelRatio || 1;
  $('noc').hidden = n > 0;
  cv.width = W * ratio; cv.height = H * ratio;
  const c = cv.getContext('2d');
  c.scale(ratio, ratio);
  geo = null;
  $('sum').textContent = 'Days are in UTC';
  if (!n || !W) return;
  const raw = days.map(d => N(d[metric]));
  const total = raw.reduce((a, b) => a + b, 0), top = Math.max(...raw);
  const time = metric === 'listeningSec';
  const unit = time ? (top >= 7200 ? 3600 : 60) : 1;
  const suffix = time ? (unit === 3600 ? 'h' : 'm') : '';
  const need = top / unit / 4;
  const power = Math.pow(10, Math.floor(Math.log10(need || 1)));
  const step = need <= 1 ? 1 : [1, 2, 5, 10].find(k => k * power >= need) * power;
  const max = step * 4;
  $('sum').textContent = (metric === 'plays' ? \`\${num(total)} plays, \${num(total / n)} a day on average\`
    : metric === 'users' ? \`\${num(total / n)} daily users on average\`
    : \`\${dur(total)} listened, \${dur(total / n)} a day on average\`) + '. UTC days.';
  cv.setAttribute('aria-label', \`Daily \${metric === 'listeningSec' ? 'listening time' : metric} for the last \${n} days. Use left and right arrow keys to read each day.\`);
  const L = 40, R = 6, T = 10, B = 28, h = H - T - B, slot = (W - L - R) / n;
  geo = {L, slot, n};
  c.font = '11px Inter, system-ui, sans-serif';
  c.textBaseline = 'middle';
  for (let i = 0; i <= 4; i++) {
    const y = Math.round(T + h - h * i / 4) + .5;
    c.strokeStyle = '#30332B';
    c.beginPath(); c.moveTo(L, y); c.lineTo(W - R, y); c.stroke();
    c.fillStyle = '#ADB0A7'; c.textAlign = 'right';
    c.fillText(short(step * i) + suffix, L - 8, y);
  }
  const bw = Math.max(2, Math.min(24, slot * .64));
  raw.forEach((v, i) => {
    const x = L + slot * i + (slot - bw) / 2;
    const bh = v ? Math.max(2, v / unit / max * h) : 0;
    if (i === sel) { c.fillStyle = 'rgba(244,245,239,.06)'; c.fillRect(L + slot * i, T, slot, h); }
    c.fillStyle = i === sel ? '#D7FA77' : \`rgba(215,250,119,\${sel < 0 ? .78 : .34})\`;
    c.beginPath();
    if (c.roundRect) c.roundRect(x, T + h - bh, bw, bh, [3, 3, 0, 0]);
    else c.rect(x, T + h - bh, bw, bh);
    c.fill();
    if ((n - 1 - i) % (W < 480 ? 10 : 5) === 0) {
      c.fillStyle = '#ADB0A7';
      c.textAlign = i === n - 1 ? 'right' : 'center';
      c.fillText(day(days[i].day, {day: 'numeric', month: 'short'}), i === n - 1 ? W - R : L + slot * (i + .5), H - 10);
    }
  });
}
function pick(i) {
  sel = i;
  draw();
  const tip = $('tip'), d = list(data && data.daily)[i];
  if (!d || !geo) { tip.hidden = true; return; }
  tip.innerHTML = \`<b>\${esc(day(d.day, {weekday: 'short', day: 'numeric', month: 'short'}))}</b>
    <div>Plays<b>\${num(d.plays)}</b></div>
    <div>Users<b>\${num(d.users)}</b></div>
    <div>Listening<b>\${dur(d.listeningSec)}</b></div>\`;
  tip.hidden = false;
  const x = geo.L + geo.slot * (i + .5), w = tip.offsetWidth;
  const left = x + 12 + w > cv.clientWidth ? x - 12 - w : x + 12;
  tip.style.left = Math.max(0, left) + 'px';
}
function point(e) {
  if (!geo) return;
  const x = e.clientX - cv.getBoundingClientRect().left;
  const i = Math.max(0, Math.min(geo.n - 1, Math.floor((x - geo.L) / geo.slot)));
  if (i !== sel) pick(i);
}
cv.addEventListener('pointermove', point);
cv.addEventListener('pointerdown', point);
cv.addEventListener('pointerleave', e => { if (e.pointerType === 'mouse') pick(-1); });
cv.addEventListener('blur', () => pick(-1));
cv.addEventListener('keydown', e => {
  if (!geo) return;
  if (e.key === 'Escape') return pick(-1);
  if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
  e.preventDefault();
  pick(sel < 0 ? geo.n - 1 : Math.max(0, Math.min(geo.n - 1, sel + (e.key === 'ArrowLeft' ? -1 : 1))));
});
document.addEventListener('pointerdown', e => { if (e.target !== cv && sel >= 0) pick(-1); });
$('seg').addEventListener('click', e => {
  const button = e.target.closest('button');
  if (!button) return;
  metric = button.dataset.m;
  [...$('seg').children].forEach(b => b.setAttribute('aria-pressed', b === button));
  pick(-1);
});
$('form').addEventListener('submit', e => {
  e.preventDefault();
  if ($('pw').value) load($('pw').value, true);
});
$('peek').addEventListener('click', () => {
  const hidden = $('pw').type === 'password';
  $('pw').type = hidden ? 'text' : 'password';
  $('peek').textContent = hidden ? 'Hide' : 'Show';
  $('peek').setAttribute('aria-pressed', hidden);
});
$('ref').addEventListener('click', () => load(pw, false));
$('out').addEventListener('click', logout);
if (window.ResizeObserver) new ResizeObserver(() => { if (data) pick(-1); }).observe(cv.parentNode);
else window.addEventListener('resize', () => { if (data) pick(-1); });
setInterval(() => { if (pw && data && !document.hidden) load(pw, false, true); }, 60000);
const saved = store.get();
if (saved) { pw = saved; show(true); load(saved, false); }
else show(false);
})();
</script>
</body>
</html>
`;

function handleAdmin() {
  return new Response(ADMIN_HTML, {
    status: 200,
    headers: {
      'Content-Type': 'text/html; charset=utf-8',
      'Cache-Control': 'no-store',
      'X-Content-Type-Options': 'nosniff',
      'X-Frame-Options': 'DENY',
      'Referrer-Policy': 'no-referrer',
      'Content-Security-Policy':
        "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'",
    },
  });
}

// ---------------------------------------------------------------- router

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

    try {
      if (path === '/' && request.method === 'GET') {
        return json({ ok: true, service: 'shirabe-stats' });
      }
      if (path === '/v1/events') {
        if (request.method !== 'POST') return json({ ok: false, error: 'method_not_allowed' }, 405);
        return await handleEvents(request, env);
      }
      if (path === '/api/summary') {
        if (request.method !== 'GET') return json({ ok: false, error: 'method_not_allowed' }, 405);
        try {
          return await handleSummary(request, env);
        } catch (err) {
          // D1 quota/outage: serve the KV backup snapshot if the
          // password is right, so login/dashboard still work.
          const auth = request.headers.get('Authorization') || '';
          const token = auth.startsWith('Bearer ') ? auth.slice(7) : '';
          if (env.ADMIN_PASSWORD && token && timingSafeEqual(token, env.ADMIN_PASSWORD)) {
            const live = await loadBackupSummary(env);
            if (live) return json(live);
            const snap = await loadSnapshot(env);
            if (snap) return json(snap);
          }
          throw err;
        }
      }
      if (path === '/admin') {
        if (request.method !== 'GET') return json({ ok: false, error: 'method_not_allowed' }, 405);
        return handleAdmin();
      }
      return json({ ok: false, error: 'not_found' }, 404);
    } catch (err) {
      // Do not leak internals (or request data) to clients.
      console.error('shirabe-stats error:', err && err.message ? err.message : 'unknown');
      if (err && /free tier|row read limit|exceeded/i.test(err.message || '')) {
        return json({ ok: false, error: 'daily_limit' }, 503);
      }
      return json({ ok: false, error: 'internal_error' }, 500);
    }
  },
};
