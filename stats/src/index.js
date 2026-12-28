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
// Tommy redesign (2026-12-28). API data rendered with esc() escaping
// on every interpolated value, so titles/artists cannot inject markup.
// The password lives only in sessionStorage.

const ADMIN_HTML = `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<meta name="robots" content="noindex, nofollow">
<title>Shirabe Admin</title>
<style>
:root{
  --bg:#10110F; --surface:#20221E; --surface2:#262822; --lime:#D7FA77;
  --text:#F4F5EF; --muted:#ADB0A7; --border:#30332B; --danger:#FF8A7A;
  --radius:16px;
}
*{box-sizing:border-box;margin:0;padding:0}
body{background:var(--bg);color:var(--text);font-family:Inter,-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;-webkit-font-smoothing:antialiased;min-height:100vh}
h1,h2,h3,.stat-value,.brand{font-family:"Plus Jakarta Sans",Inter,-apple-system,sans-serif}
button{font:inherit;cursor:pointer}
input{font:inherit}
.hidden{display:none!important}

/* ---------- Login ---------- */
.login-wrap{min-height:100vh;display:flex;align-items:center;justify-content:center;padding:20px}
.login-card{width:100%;max-width:380px;background:var(--surface);border:1px solid var(--border);border-radius:20px;padding:36px 30px}
.brand{display:flex;align-items:center;gap:12px;margin-bottom:8px}
.brand-mark{width:40px;height:40px;border-radius:12px;background:var(--lime);color:#10110F;display:flex;align-items:center;justify-content:center;font-weight:800;font-size:20px}
.brand-name{font-size:22px;font-weight:800;letter-spacing:-.02em}
.brand-sub{color:var(--muted);font-size:13px;margin-bottom:28px}
.field label{display:block;font-size:13px;color:var(--muted);margin-bottom:8px}
.field input{width:100%;background:var(--bg);border:1px solid var(--border);border-radius:12px;color:var(--text);padding:13px 14px;font-size:15px;outline:none}
.field input:focus{border-color:var(--lime)}
.btn-primary{width:100%;margin-top:18px;background:var(--lime);color:#10110F;border:none;border-radius:12px;padding:13px;font-weight:700;font-size:15px}
.btn-primary:disabled{opacity:.55;cursor:wait}
.login-error{margin-top:14px;color:var(--danger);font-size:13px;min-height:16px}

/* ---------- Layout ---------- */
.topbar{position:sticky;top:0;z-index:10;background:rgba(16,17,15,.92);backdrop-filter:blur(8px);border-bottom:1px solid var(--border)}
.topbar-inner{max-width:1180px;margin:0 auto;padding:14px 20px;display:flex;align-items:center;gap:14px}
.topbar .brand{margin:0;flex:1}
.topbar .brand-mark{width:34px;height:34px;font-size:17px;border-radius:10px}
.topbar .brand-name{font-size:18px}
.btn-ghost{background:transparent;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:8px 14px;font-size:13px;font-weight:600}
.btn-ghost:hover{border-color:var(--lime);color:var(--lime)}
main{max-width:1180px;margin:0 auto;padding:24px 20px 48px}
.page-head{display:flex;flex-wrap:wrap;align-items:baseline;gap:10px;margin-bottom:20px}
.page-head h1{font-size:26px;font-weight:800;letter-spacing:-.02em}
.page-head .updated{color:var(--muted);font-size:13px}
.banner{border:1px solid var(--border);background:var(--surface);border-radius:var(--radius);padding:16px 18px;color:var(--muted);font-size:14px;margin-bottom:20px}
.banner.error{border-color:var(--danger);color:var(--danger)}

/* ---------- Stats ---------- */
.stats{display:grid;grid-template-columns:repeat(2,1fr);gap:12px;margin-bottom:16px}
.stat{background:var(--surface);border:1px solid var(--border);border-radius:var(--radius);padding:18px}
.stat-label{font-size:12px;text-transform:uppercase;letter-spacing:.08em;color:var(--muted);margin-bottom:8px}
.stat-value{font-size:30px;font-weight:800;letter-spacing:-.02em;line-height:1.1}
.stat-sub{font-size:13px;color:var(--muted);margin-top:6px}
.stat.accent .stat-value{color:var(--lime)}

/* ---------- Panels ---------- */
.panel{background:var(--surface);border:1px solid var(--border);border-radius:var(--radius);padding:20px;margin-bottom:16px}
.panel-head{display:flex;flex-wrap:wrap;align-items:center;gap:10px;margin-bottom:16px}
.panel-head h2{font-size:17px;font-weight:700;flex:1}
.panel-head .hint{color:var(--muted);font-size:12px}
.seg{display:flex;background:var(--bg);border:1px solid var(--border);border-radius:10px;padding:3px;gap:2px}
.seg button{background:transparent;border:none;color:var(--muted);border-radius:8px;padding:6px 12px;font-size:13px;font-weight:600}
.seg button.active{background:var(--lime);color:#10110F}
.chart-box{position:relative}
canvas#chart{width:100%;height:240px;display:block}
.chart-tip{position:absolute;pointer-events:none;background:#0B0C0A;border:1px solid var(--border);border-radius:10px;padding:8px 11px;font-size:12px;line-height:1.5;white-space:nowrap;opacity:0;transition:opacity .12s;z-index:2}
.chart-tip b{color:var(--lime)}
.grid2{display:grid;grid-template-columns:1fr;gap:16px}
.grid2 .panel{margin-bottom:0}
.grid2-wrap{display:grid;gap:16px;margin-bottom:16px}

/* ---------- Lists ---------- */
.rows{display:flex;flex-direction:column}
.row{display:grid;grid-template-columns:28px 1fr auto;gap:12px;align-items:center;padding:11px 0;border-bottom:1px solid var(--border)}
.row:last-child{border-bottom:none}
.rank{width:24px;height:24px;border-radius:8px;background:var(--surface2);color:var(--muted);display:flex;align-items:center;justify-content:center;font-size:12px;font-weight:700}
.row:first-child .rank{background:var(--lime);color:#10110F}
.row-main{min-width:0}
.row-title{font-size:14px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.row-sub{font-size:12px;color:var(--muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:2px}
.bar{height:5px;background:var(--bg);border-radius:3px;margin-top:8px;overflow:hidden}
.bar i{display:block;height:100%;background:var(--lime);border-radius:3px}
.row-num{text-align:right}
.row-num .n{font-size:15px;font-weight:700}
.row-num .u{font-size:11px;color:var(--muted)}
.empty{color:var(--muted);font-size:14px;padding:14px 0;text-align:center}
footer{color:var(--muted);font-size:12px;text-align:center;padding:8px 20px 32px}

@media(min-width:720px){
  .stats{grid-template-columns:repeat(3,1fr)}
  .grid2{grid-template-columns:1fr 1fr}
  canvas#chart{height:280px}
  .page-head h1{font-size:30px}
}
@media(min-width:1024px){
  .stats{grid-template-columns:repeat(5,1fr)}
  .stat-value{font-size:32px}
}
</style>
</head>
<body>

<!-- Login -->
<section id="loginView" class="login-wrap">
  <form class="login-card" id="loginForm">
    <div class="brand"><div class="brand-mark">S</div><div class="brand-name">Shirabe</div></div>
    <p class="brand-sub">Admin dashboard — sign in to view listening stats.</p>
    <div class="field">
      <label for="password">Admin password</label>
      <input id="password" type="password" autocomplete="current-password" required>
    </div>
    <button class="btn-primary" id="loginBtn" type="submit">Sign in</button>
    <p class="login-error" id="loginError" role="alert"></p>
  </form>
</section>

<!-- Dashboard -->
<div id="dashView" class="hidden">
  <header class="topbar">
    <div class="topbar-inner">
      <div class="brand"><div class="brand-mark">S</div><div class="brand-name">Shirabe Admin</div></div>
      <button class="btn-ghost" id="refreshBtn" type="button">Refresh</button>
      <button class="btn-ghost" id="logoutBtn" type="button">Log out</button>
    </div>
  </header>
  <main>
    <div class="page-head">
      <h1>Overview</h1>
      <span class="updated" id="updatedAt"></span>
    </div>
    <div class="banner hidden" id="banner"></div>

    <section class="stats" id="stats"></section>

    <section class="panel">
      <div class="panel-head">
        <h2>Last 30 days</h2>
        <span class="hint">UTC days</span>
        <div class="seg" id="metricSeg">
          <button type="button" data-metric="plays" class="active">Plays</button>
          <button type="button" data-metric="users">Users</button>
          <button type="button" data-metric="listeningSec">Listening</button>
        </div>
      </div>
      <div class="chart-box">
        <canvas id="chart"></canvas>
        <div class="chart-tip" id="chartTip"></div>
      </div>
    </section>

    <div class="grid2-wrap">
      <div class="grid2">
        <section class="panel">
          <div class="panel-head"><h2>Top songs</h2><span class="hint">by plays</span></div>
          <div class="rows" id="topSongs"></div>
        </section>
        <section class="panel">
          <div class="panel-head"><h2>Top artists</h2><span class="hint">by plays</span></div>
          <div class="rows" id="topArtists"></div>
        </section>
      </div>
      <div class="grid2">
        <section class="panel">
          <div class="panel-head"><h2>Countries</h2><span class="hint">users</span></div>
          <div class="rows" id="countries"></div>
        </section>
        <section class="panel">
          <div class="panel-head"><h2>App versions</h2><span class="hint">users</span></div>
          <div class="rows" id="versions"></div>
        </section>
      </div>
    </div>
  </main>
  <footer>Shirabe stats · data from /api/summary</footer>
</div>

<script>
(function(){
  "use strict";
  var KEY = "shirabe_admin_pw";
  var state = { data:null, metric:"plays" };

  var $ = function(id){ return document.getElementById(id); };
  var loginView=$("loginView"), dashView=$("dashView"), banner=$("banner");

  function fmt(n){
    n = Number(n)||0;
    return n.toLocaleString("en-US");
  }
  function fmtHours(sec){
    var h = (Number(sec)||0)/3600;
    if(h >= 100) return fmt(Math.round(h));
    if(h >= 10) return h.toFixed(1);
    return h.toFixed(2).replace(/0+$/,"").replace(/\.$/,"");
  }
  function fmtDur(sec){
    sec = Number(sec)||0;
    if(sec < 3600) return Math.round(sec/60) + " min";
    return fmtHours(sec) + " h";
  }
  function esc(s){
    return String(s==null?"":s).replace(/[&<>"']/g,function(c){
      return {"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c];
    });
  }
  function showBanner(msg,isError){
    banner.textContent = msg;
    banner.className = "banner" + (isError ? " error" : "");
  }
  function hideBanner(){ banner.className = "banner hidden"; }

  function fetchSummary(pw){
    return fetch("/api/summary",{
      headers:{ "Authorization":"Bearer " + pw },
      cache:"no-store"
    }).then(function(res){
      if(res.status === 401){ var e=new Error("unauthorized"); e.code=401; throw e; }
      if(!res.ok) throw new Error("Request failed (" + res.status + ")");
      return res.json();
    });
  }

  function enterDashboard(pw,data){
    sessionStorage.setItem(KEY,pw);
    state.data = data;
    loginView.classList.add("hidden");
    dashView.classList.remove("hidden");
    render();
  }
  function logout(){
    sessionStorage.removeItem(KEY);
    state.data = null;
    dashView.classList.add("hidden");
    loginView.classList.remove("hidden");
    $("password").value = "";
  }

  $("loginForm").addEventListener("submit",function(ev){
    ev.preventDefault();
    var pw = $("password").value;
    var btn = $("loginBtn"), err = $("loginError");
    err.textContent = "";
    btn.disabled = true; btn.textContent = "Signing in…";
    fetchSummary(pw).then(function(data){
      enterDashboard(pw,data);
    }).catch(function(e){
      err.textContent = e.code===401 ? "Wrong password. Try again." : "Could not reach the server. Try again.";
    }).finally(function(){
      btn.disabled = false; btn.textContent = "Sign in";
    });
  });

  $("logoutBtn").addEventListener("click",logout);
  $("refreshBtn").addEventListener("click",function(){
    var pw = sessionStorage.getItem(KEY);
    if(!pw){ logout(); return; }
    var btn = $("refreshBtn");
    btn.disabled = true; btn.textContent = "Refreshing…";
    fetchSummary(pw).then(function(data){
      state.data = data; hideBanner(); render();
    }).catch(function(e){
      if(e.code===401){ logout(); $("loginError").textContent = "Session expired. Sign in again."; }
      else showBanner("Refresh failed — showing the last loaded data.",true);
    }).finally(function(){
      btn.disabled = false; btn.textContent = "Refresh";
    });
  });

  $("metricSeg").addEventListener("click",function(ev){
    var b = ev.target.closest("button[data-metric]");
    if(!b) return;
    state.metric = b.dataset.metric;
    Array.prototype.forEach.call(this.children,function(x){
      x.classList.toggle("active", x===b);
    });
    drawChart();
  });

  function statCard(label,value,sub,accent){
    return '<div class="stat'+(accent?" accent":"")+'">' +
      '<div class="stat-label">'+esc(label)+'</div>' +
      '<div class="stat-value">'+esc(value)+'</div>' +
      (sub ? '<div class="stat-sub">'+esc(sub)+'</div>' : "") +
      "</div>";
  }

  function renderStats(d){
    var avgPerUser = d.totalUsers ? (d.totalPlays/d.totalUsers) : 0;
    $("stats").innerHTML =
      statCard("Total users", fmt(d.totalUsers), fmt(d.activeToday)+" active today", true) +
      statCard("Active today", fmt(d.activeToday),
        d.totalUsers ? Math.round(100*d.activeToday/d.totalUsers)+"% of all users" : "") +
      statCard("Plays today", fmt(d.playsToday), "") +
      statCard("Total plays", fmt(d.totalPlays),
        avgPerUser ? avgPerUser.toFixed(1)+" per user" : "") +
      statCard("Listening time", fmtHours(d.totalListeningSec)+" h", "all time");
  }

  function renderRows(el,items,main,sub,num,unit){
    if(!items || !items.length){
      el.innerHTML = '<p class="empty">No data yet.</p>';
      return;
    }
    var max = Math.max.apply(null, items.map(function(x){ return Number(x._bar)||0; })) || 1;
    el.innerHTML = items.map(function(x,i){
      var pct = Math.max(2, Math.round(100*(Number(x._bar)||0)/max));
      return '<div class="row">' +
        '<div class="rank">'+(i+1)+"</div>" +
        '<div class="row-main">' +
          '<div class="row-title">'+esc(main(x))+"</div>" +
          (sub(x) ? '<div class="row-sub">'+esc(sub(x))+"</div>" : "") +
          '<div class="bar"><i style="width:'+pct+'%"></i></div>' +
        "</div>" +
        '<div class="row-num"><div class="n">'+esc(num(x))+'</div><div class="u">'+esc(unit)+"</div></div>" +
      "</div>";
    }).join("");
  }

  function renderLists(d){
    renderRows($("topSongs"),
      (d.topSongs||[]).map(function(s){ s._bar=s.plays; return s; }),
      function(s){ return s.title || s.songId || "Unknown song"; },
      function(s){ return (s.artist||"") + (s.listeningSec ? " · " + fmtDur(s.listeningSec) : ""); },
      function(s){ return fmt(s.plays); }, "plays");

    renderRows($("topArtists"),
      (d.topArtists||[]).map(function(a){ a._bar=a.plays; return a; }),
      function(a){ return a.artist || "Unknown artist"; },
      function(a){ return a.listeningSec ? fmtDur(a.listeningSec)+" listened" : ""; },
      function(a){ return fmt(a.plays); }, "plays");

    var totalCountry = (d.countries||[]).reduce(function(t,c){ return t+(Number(c.users)||0); },0);
    renderRows($("countries"),
      (d.countries||[]).map(function(c){ c._bar=c.users; return c; }),
      function(c){ return c.country || "Unknown"; },
      function(c){ return totalCountry ? Math.round(100*c.users/totalCountry)+"% of users" : ""; },
      function(c){ return fmt(c.users); }, "users");

    var totalVersion = (d.versions||[]).reduce(function(t,v){ return t+(Number(v.users)||0); },0);
    renderRows($("versions"),
      (d.versions||[]).map(function(v){ v._bar=v.users; return v; }),
      function(v){ return "v" + (v.version || "?"); },
      function(v){ return totalVersion ? Math.round(100*v.users/totalVersion)+"% of users" : ""; },
      function(v){ return fmt(v.users); }, "users");
  }

  /* ---------- Chart ---------- */
  var chartGeom = null;
  function metricValue(day){
    var v = Number(day[state.metric])||0;
    return state.metric==="listeningSec" ? v/3600 : v;
  }
  function metricLabel(v){
    return state.metric==="listeningSec" ? fmtHours(v*3600)+" h" : fmt(Math.round(v));
  }
  function drawChart(){
    var canvas = $("chart");
    if(!canvas || !state.data) return;
    var daily = state.data.daily || [];
    var dpr = window.devicePixelRatio || 1;
    var w = canvas.clientWidth, h = canvas.clientHeight;
    canvas.width = w*dpr; canvas.height = h*dpr;
    var ctx = canvas.getContext("2d");
    ctx.setTransform(dpr,0,0,dpr,0,0);
    ctx.clearRect(0,0,w,h);

    var padL=44, padR=10, padT=14, padB=28;
    var plotW = w-padL-padR, plotH = h-padT-padB;
    var values = daily.map(metricValue);
    var max = Math.max.apply(null, values.concat([0]));
    max = max>0 ? max*1.15 : 1;

    ctx.font = "11px Inter, sans-serif";
    ctx.textBaseline = "middle";
    for(var g=0; g<=3; g++){
      var gy = padT + plotH - (plotH*g/3);
      ctx.strokeStyle = "#30332B"; ctx.lineWidth = 1;
      ctx.beginPath(); ctx.moveTo(padL,gy); ctx.lineTo(w-padR,gy); ctx.stroke();
      ctx.fillStyle = "#ADB0A7"; ctx.textAlign = "right";
      ctx.fillText(metricLabel(max*g/3), padL-8, gy);
    }
    if(!daily.length){
      ctx.fillStyle = "#ADB0A7"; ctx.textAlign = "center";
      ctx.fillText("No daily data yet.", w/2, h/2);
      chartGeom = null;
      return;
    }
    var step = daily.length>1 ? plotW/(daily.length-1) : plotW;
    var pts = values.map(function(v,i){
      return { x: padL + step*i, y: padT + plotH - (plotH*v/max), day:daily[i], v:v };
    });
    chartGeom = { pts:pts, padL:padL, step:step };

    /* area */
    ctx.beginPath();
    pts.forEach(function(p,i){ i?ctx.lineTo(p.x,p.y):ctx.moveTo(p.x,p.y); });
    ctx.lineTo(pts[pts.length-1].x, padT+plotH);
    ctx.lineTo(pts[0].x, padT+plotH);
    ctx.closePath();
    ctx.fillStyle = "rgba(215,250,119,.14)";
    ctx.fill();
    /* line */
    ctx.beginPath();
    pts.forEach(function(p,i){ i?ctx.lineTo(p.x,p.y):ctx.moveTo(p.x,p.y); });
    ctx.strokeStyle = "#D7FA77"; ctx.lineWidth = 2.5; ctx.lineJoin="round"; ctx.stroke();
    /* last point */
    var last = pts[pts.length-1];
    ctx.beginPath(); ctx.arc(last.x,last.y,4,0,Math.PI*2);
    ctx.fillStyle = "#D7FA77"; ctx.fill();
    ctx.strokeStyle = "#10110F"; ctx.lineWidth = 2; ctx.stroke();
    /* x labels: first, middle, last */
    ctx.fillStyle = "#ADB0A7";
    [0, Math.floor((daily.length-1)/2), daily.length-1].forEach(function(i,idx){
      ctx.textAlign = idx===0 ? "left" : (idx===2 ? "right" : "center");
      ctx.fillText(String(daily[i].day||"").slice(5), pts[i].x, h-12);
    });
  }

  function chartHover(ev){
    var tip = $("chartTip");
    if(!chartGeom){ tip.style.opacity = 0; return; }
    var rect = $("chart").getBoundingClientRect();
    var x = (ev.touches ? ev.touches[0].clientX : ev.clientX) - rect.left;
    var i = Math.round((x - chartGeom.padL) / (chartGeom.step || 1));
    i = Math.max(0, Math.min(chartGeom.pts.length-1, i));
    var p = chartGeom.pts[i], d = p.day;
    tip.innerHTML = "<b>"+esc(d.day)+"</b><br>" +
      "Plays: "+fmt(d.plays)+"<br>Users: "+fmt(d.users)+
      "<br>Listening: "+fmtDur(d.listeningSec);
    tip.style.opacity = 1;
    var tx = Math.min(Math.max(p.x-50,0), rect.width-130);
    tip.style.left = tx+"px";
    tip.style.top = Math.max(p.y-96,0)+"px";
  }
  $("chart").addEventListener("mousemove",chartHover);
  $("chart").addEventListener("touchmove",chartHover,{passive:true});
  $("chart").addEventListener("mouseleave",function(){ $("chartTip").style.opacity = 0; });

  var resizeTimer;
  window.addEventListener("resize",function(){
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(drawChart,120);
  });

  function render(){
    var d = state.data || {};
    $("updatedAt").textContent = "Updated " + new Date().toLocaleTimeString([], {hour:"2-digit",minute:"2-digit"});
    renderStats(d);
    renderLists(d);
    drawChart();
  }

  /* Restore session */
  var saved = sessionStorage.getItem(KEY);
  if(saved){
    fetchSummary(saved).then(function(data){
      enterDashboard(saved,data);
    }).catch(function(){
      sessionStorage.removeItem(KEY);
    });
  }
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
