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

const MAX_EVENTS_PER_REQUEST = 200;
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
      await env.DB.batch([
        env.DB.prepare(
          `CREATE UNIQUE INDEX IF NOT EXISTS idx_events_event_uuid
           ON events (event_uuid)
           WHERE event_uuid IS NOT NULL AND event_uuid <> ''`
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
  await ensureMigrated(env);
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
  const androidVersion = str(body.androidVersion, 50);
  const country = str(body.country, 10).toUpperCase();

  const now = Date.now();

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

  const statements = [
    env.DB.prepare(
      `INSERT INTO installs (install_id, first_seen, last_seen, app_version, android_version, country)
       VALUES (?1, ?2, ?2, ?3, ?4, ?5)
       ON CONFLICT (install_id) DO UPDATE SET
         last_seen = excluded.last_seen,
         app_version = CASE WHEN excluded.app_version <> '' THEN excluded.app_version ELSE installs.app_version END,
         android_version = CASE WHEN excluded.android_version <> '' THEN excluded.android_version ELSE installs.android_version END,
         country = CASE WHEN excluded.country <> '' THEN excluded.country ELSE installs.country END`
    ).bind(installId, now, appVersion, androidVersion, country),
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
}

// ----------------------------------------------------------- GET summary

async function handleSummary(request, env) {
  if (!env.ADMIN_PASSWORD) {
    return json({ ok: false, error: 'admin_password_not_configured' }, 503);
  }
  const auth = request.headers.get('Authorization') || '';
  const token = auth.startsWith('Bearer ') ? auth.slice('Bearer '.length) : '';
  if (!token || !timingSafeEqual(token, env.ADMIN_PASSWORD)) {
    return json({ ok: false, error: 'unauthorized' }, 401);
  }

  const now = Date.now();
  const today = utcDay(now);
  const sinceDay = utcDay(now - 29 * DAY_MS); // inclusive: last 30 UTC days

  const [totals, todayRow, dailyRows, topSongs, topArtists, countries, versions] = await Promise.all([
    env.DB.prepare(
      `SELECT (SELECT COUNT(*) FROM installs) AS total_users,
              (SELECT COUNT(*) FROM events) AS total_plays,
              (SELECT COALESCE(SUM(listened_sec), 0) FROM events) AS total_listening_sec`
    ).first(),
    env.DB.prepare(
      `SELECT COUNT(DISTINCT install_id) AS users,
              COUNT(*) AS plays
       FROM events WHERE day = ?1`
    ).bind(today).first(),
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

  return json({
    totalUsers: totals ? totals.total_users : 0,
    activeToday: todayRow ? todayRow.users : 0,
    playsToday: todayRow ? todayRow.plays : 0,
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
  });
}

// ------------------------------------------------------------- dashboard
// Single self-contained page: no external CDN, fonts, or images.
// All API data is rendered via textContent / createElement (never
// innerHTML), so song titles/artists cannot inject markup (XSS-safe).
// The password lives only in sessionStorage.

const ADMIN_HTML = `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>Shirabe Stats</title>
<style>
  * { box-sizing: border-box; }
  body { margin: 0; background: #10110F; color: #F4F5EF;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif; }
  main { max-width: 1080px; margin: 0 auto; padding: 24px 16px 48px; }
  h1 { font-size: 24px; margin: 0 0 4px; }
  h1 .accent { color: #D7FA77; }
  h2 { font-size: 16px; margin: 0 0 12px; }
  .sub { color: #A9ADA0; font-size: 13px; margin-bottom: 20px; }
  .card { background: #20221E; border: 1px solid #2E312A; border-radius: 14px; padding: 16px; }
  .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 12px; margin-bottom: 12px; }
  .stat .label { color: #A9ADA0; font-size: 12px; text-transform: uppercase; letter-spacing: .06em; }
  .stat .value { font-size: 30px; font-weight: 700; margin-top: 4px; color: #D7FA77; }
  .cols { display: grid; grid-template-columns: repeat(auto-fit, minmax(300px, 1fr)); gap: 12px; margin-top: 12px; }
  table { width: 100%; border-collapse: collapse; font-size: 13px; }
  th, td { text-align: left; padding: 6px 8px; border-bottom: 1px solid #2E312A; vertical-align: top; }
  th { color: #A9ADA0; font-weight: 600; }
  td.num, th.num { text-align: right; white-space: nowrap; }
  .muted { color: #A9ADA0; }
  .legend { font-size: 12px; color: #A9ADA0; margin-top: 8px; }
  .swatch { display: inline-block; width: 10px; height: 10px; border-radius: 2px; margin: 0 4px 0 12px; }
  #login { max-width: 360px; margin: 12vh auto 0; }
  input[type="password"] { width: 100%; padding: 10px 12px; border-radius: 10px;
    border: 1px solid #2E312A; background: #10110F; color: #F4F5EF; font-size: 15px; }
  button { background: #D7FA77; color: #10110F; border: 0; border-radius: 10px;
    padding: 10px 16px; font-size: 14px; font-weight: 700; cursor: pointer; }
  button.ghost { background: transparent; color: #A9ADA0; border: 1px solid #2E312A; font-weight: 600; }
  #login button { width: 100%; margin-top: 12px; }
  .row { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
  .error { color: #FF9D8A; font-size: 13px; min-height: 18px; margin-top: 10px; }
  [hidden] { display: none !important; }
</style>
</head>
<body>
<main>
  <section id="login" class="card">
    <h1>Shirabe <span class="accent">Stats</span></h1>
    <p class="sub">Admin password required.</p>
    <input type="password" id="password" placeholder="Password" autocomplete="current-password">
    <button id="loginBtn" type="button">View stats</button>
    <p class="error" id="loginError"></p>
  </section>

  <section id="dash" hidden>
    <div class="row">
      <div>
        <h1>Shirabe <span class="accent">Stats</span></h1>
        <p class="sub" id="updatedAt">Day boundaries are UTC.</p>
      </div>
      <div>
        <button class="ghost" id="refreshBtn" type="button">Refresh</button>
        <button class="ghost" id="logoutBtn" type="button">Log out</button>
      </div>
    </div>
    <div class="grid" id="cards"></div>
    <div class="card">
      <h2>Last 30 days</h2>
      <div id="chart"></div>
      <p class="legend">Bars per UTC day, each series scaled to its own maximum.
        <span class="swatch" style="background:#D7FA77"></span>plays
        <span class="swatch" style="background:#F4F5EF"></span>users</p>
    </div>
    <div class="cols">
      <div class="card"><h2>Top songs</h2><div id="topSongs"></div></div>
      <div class="card"><h2>Top artists</h2><div id="topArtists"></div></div>
      <div class="card"><h2>Countries</h2><div id="countries"></div></div>
      <div class="card"><h2>App versions</h2><div id="versions"></div></div>
    </div>
  </section>
</main>
<script>
(function () {
  'use strict';
  var KEY = 'shirabeStatsPassword';
  var loginEl = document.getElementById('login');
  var dashEl = document.getElementById('dash');
  var pwEl = document.getElementById('password');
  var errEl = document.getElementById('loginError');

  function el(tag, text, className) {
    var node = document.createElement(tag);
    if (text !== undefined && text !== null) node.textContent = String(text);
    if (className) node.className = className;
    return node;
  }
  function fmt(n) { return Number(n || 0).toLocaleString('en-US'); }
  function hours(sec) { return (Number(sec || 0) / 3600).toFixed(1) + ' h'; }

  function statCard(label, value) {
    var card = el('div', null, 'card stat');
    card.appendChild(el('div', label, 'label'));
    card.appendChild(el('div', value, 'value'));
    return card;
  }

  function renderChart(daily) {
    var host = document.getElementById('chart');
    host.textContent = '';
    var W = 1000, H = 220, PAD = 8;
    var maxPlays = 1, maxUsers = 1;
    daily.forEach(function (d) {
      if (d.plays > maxPlays) maxPlays = d.plays;
      if (d.users > maxUsers) maxUsers = d.users;
    });
    var svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('viewBox', '0 0 ' + W + ' ' + H);
    svg.setAttribute('width', '100%');
    svg.setAttribute('role', 'img');
    svg.setAttribute('aria-label', 'Daily plays and users, last 30 days');
    var slot = (W - PAD * 2) / Math.max(daily.length, 1);
    var barW = Math.max(2, slot / 2 - 2);
    daily.forEach(function (d, i) {
      var x = PAD + i * slot;
      [['plays', maxPlays, '#D7FA77', 0], ['users', maxUsers, '#F4F5EF', barW + 2]].forEach(function (s) {
        var h = Math.round((d[s[0]] / s[1]) * (H - 30));
        var rect = document.createElementNS('http://www.w3.org/2000/svg', 'rect');
        rect.setAttribute('x', String(x + s[3]));
        rect.setAttribute('y', String(H - 18 - h));
        rect.setAttribute('width', String(barW));
        rect.setAttribute('height', String(Math.max(h, d[s[0]] > 0 ? 2 : 0)));
        rect.setAttribute('rx', '2');
        rect.setAttribute('fill', s[2]);
        var tip = document.createElementNS('http://www.w3.org/2000/svg', 'title');
        tip.textContent = d.day + ' — plays ' + d.plays + ', users ' + d.users +
          ', listening ' + hours(d.listeningSec);
        rect.appendChild(tip);
        svg.appendChild(rect);
      });
      if (i % 5 === 0 || i === daily.length - 1) {
        var label = document.createElementNS('http://www.w3.org/2000/svg', 'text');
        label.setAttribute('x', String(x));
        label.setAttribute('y', String(H - 4));
        label.setAttribute('fill', '#A9ADA0');
        label.setAttribute('font-size', '11');
        label.textContent = d.day.slice(5);
        svg.appendChild(label);
      }
    });
    host.appendChild(svg);
  }

  function renderTable(hostId, headers, rows) {
    var host = document.getElementById(hostId);
    host.textContent = '';
    if (!rows.length) { host.appendChild(el('p', 'No data yet.', 'muted')); return; }
    var table = el('table');
    var thead = el('thead'); var hrow = el('tr');
    headers.forEach(function (h) { hrow.appendChild(el('th', h.label, h.num ? 'num' : '')); });
    thead.appendChild(hrow); table.appendChild(thead);
    var tbody = el('tbody');
    rows.forEach(function (row) {
      var tr = el('tr');
      row.forEach(function (cell, i) { tr.appendChild(el('td', cell, headers[i].num ? 'num' : '')); });
      tbody.appendChild(tr);
    });
    table.appendChild(tbody);
    host.appendChild(table);
  }

  function render(data) {
    var cards = document.getElementById('cards');
    cards.textContent = '';
    cards.appendChild(statCard('Total users', fmt(data.totalUsers)));
    cards.appendChild(statCard('Active today (UTC)', fmt(data.activeToday)));
    cards.appendChild(statCard('Plays today', fmt(data.playsToday)));
    cards.appendChild(statCard('Total plays', fmt(data.totalPlays)));
    cards.appendChild(statCard('Total listening', hours(data.totalListeningSec)));
    document.getElementById('updatedAt').textContent =
      'Day boundaries are UTC. Updated ' + new Date().toLocaleTimeString() + '.';
    renderChart(data.daily || []);
    renderTable('topSongs',
      [{ label: 'Song' }, { label: 'Artist' }, { label: 'Plays', num: true }, { label: 'Listening', num: true }],
      (data.topSongs || []).map(function (s) {
        return [s.title || s.songId || '(untitled)', s.artist || '—', fmt(s.plays), hours(s.listeningSec)];
      }));
    renderTable('topArtists',
      [{ label: 'Artist' }, { label: 'Plays', num: true }, { label: 'Listening', num: true }],
      (data.topArtists || []).map(function (a) { return [a.artist, fmt(a.plays), hours(a.listeningSec)]; }));
    renderTable('countries',
      [{ label: 'Country' }, { label: 'Users', num: true }],
      (data.countries || []).map(function (c) { return [c.country, fmt(c.users)]; }));
    renderTable('versions',
      [{ label: 'Version' }, { label: 'Users', num: true }],
      (data.versions || []).map(function (v) { return [v.version, fmt(v.users)]; }));
  }

  function load(password) {
    errEl.textContent = '';
    return fetch('/api/summary', { headers: { 'Authorization': 'Bearer ' + password } })
      .then(function (res) {
        if (res.status === 401) throw new Error('Wrong password.');
        if (res.status === 503) throw new Error('Admin password is not configured on the server.');
        if (!res.ok) throw new Error('Request failed (' + res.status + ').');
        return res.json();
      })
      .then(function (data) {
        sessionStorage.setItem(KEY, password);
        loginEl.hidden = true;
        dashEl.hidden = false;
        render(data);
      })
      .catch(function (e) {
        sessionStorage.removeItem(KEY);
        loginEl.hidden = false;
        dashEl.hidden = true;
        errEl.textContent = e.message || 'Could not load stats.';
      });
  }

  document.getElementById('loginBtn').addEventListener('click', function () { load(pwEl.value); });
  pwEl.addEventListener('keydown', function (e) { if (e.key === 'Enter') load(pwEl.value); });
  document.getElementById('refreshBtn').addEventListener('click', function () {
    var pw = sessionStorage.getItem(KEY);
    if (pw) load(pw);
  });
  document.getElementById('logoutBtn').addEventListener('click', function () {
    sessionStorage.removeItem(KEY);
    pwEl.value = '';
    dashEl.hidden = true;
    loginEl.hidden = false;
  });

  var saved = sessionStorage.getItem(KEY);
  if (saved) load(saved);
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
        return await handleSummary(request, env);
      }
      if (path === '/admin') {
        if (request.method !== 'GET') return json({ ok: false, error: 'method_not_allowed' }, 405);
        return handleAdmin();
      }
      return json({ ok: false, error: 'not_found' }, 404);
    } catch (err) {
      // Do not leak internals (or request data) to clients.
      console.error('shirabe-stats error:', err && err.message ? err.message : 'unknown');
      return json({ ok: false, error: 'internal_error' }, 500);
    }
  },
};
