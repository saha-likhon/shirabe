// Shirabe "Listen Together" party server.
// Cloudflare Worker + Durable Object (one PartyRoom per party code).
// Protocol: see ../README.md. No names or tokens are ever logged.

const MAX_MEMBERS = 5;
const MAX_QUEUE = 25;
const MAX_HISTORY = 25;
const GRACE_MS = 45_000; // disconnected members keep their seat this long
const HEARTBEAT_MS = 5_000;
const ANCHOR_LEAD_MS = 350; // play/seek/track/next/prev start this far ahead
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"; // no I, L, O, 0, 1
const CODE_RE = /^[A-Z2-9]{6}$/;

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
  "Access-Control-Max-Age": "86400",
};

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...CORS },
  });
}

function randomCode() {
  const bytes = new Uint8Array(6);
  crypto.getRandomValues(bytes);
  let code = "";
  for (const b of bytes) code += CODE_ALPHABET[b % CODE_ALPHABET.length];
  return code;
}

function randomToken() {
  const bytes = new Uint8Array(24);
  crypto.getRandomValues(bytes);
  return [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function cleanText(value, max) {
  if (typeof value !== "string") return "";
  // Strip control characters, collapse whitespace, cap length.
  return value.replace(/[\u0000-\u001f\u007f]/g, " ").replace(/\s+/g, " ").trim().slice(0, max);
}

function cleanName(value) {
  return cleanText(value, 32) || "Guest";
}

// Returns a sanitized track, or null if the track is unusable.
function cleanTrack(raw) {
  if (!raw || typeof raw !== "object") return null;
  const id = cleanText(raw.id, 128);
  const title = cleanText(raw.title, 200);
  if (!id || !title) return null;
  let source = "YouTube";
  if (raw.source !== undefined && raw.source !== null && raw.source !== "") {
    const s = String(raw.source).toLowerCase();
    if (s === "youtube") source = "YouTube";
    else if (s === "archive") source = "Archive";
    else return null;
  }
  let art = cleanText(raw.art, 500);
  if (art && !/^https?:\/\//i.test(art)) art = "";
  let seconds = Number(raw.seconds);
  if (!Number.isFinite(seconds) || seconds < 0) seconds = 0;
  seconds = Math.min(Math.round(seconds), 86_400);
  return { id, title, artist: cleanText(raw.artist, 200), art, seconds, source };
}

function cleanQueue(raw) {
  if (!Array.isArray(raw)) return [];
  const out = [];
  for (const item of raw) {
    const track = cleanTrack(item);
    if (track) out.push(track);
    if (out.length >= MAX_QUEUE) break;
  }
  return out;
}

async function readJson(request) {
  const text = await request.text();
  if (text.length > 65_536) throw new Error("body too large");
  if (!text) return {};
  return JSON.parse(text);
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS });
    }
    if (path === "/" && request.method === "GET") {
      return json({ ok: true, service: "shirabe-party" });
    }

    if (path === "/party/create" && request.method === "POST") {
      let body;
      try {
        body = await readJson(request);
      } catch {
        return json({ ok: false, error: "invalid json" }, 400);
      }
      const name = cleanName(body.name);
      const hostOnly = body.hostOnly === true;
      for (let attempt = 0; attempt < 10; attempt++) {
        const code = randomCode();
        const stub = env.PARTY.get(env.PARTY.idFromName(code));
        const res = await stub.fetch("https://party/internal/create", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ code, name, hostOnly }),
        });
        if (res.status !== 409) return res; // 409 = code collision, retry
      }
      return json({ ok: false, error: "could not allocate a code" }, 503);
    }

    const match = path.match(/^\/party\/([^/]+)\/(join|ws)$/);
    if (match) {
      const code = decodeURIComponent(match[1]).toUpperCase();
      if (!CODE_RE.test(code)) return json({ ok: false, error: "party not found" }, 404);
      const stub = env.PARTY.get(env.PARTY.idFromName(code));
      if (match[2] === "join") {
        if (request.method !== "POST") return json({ ok: false, error: "method not allowed" }, 405);
        let body;
        try {
          body = await readJson(request);
        } catch {
          return json({ ok: false, error: "invalid json" }, 400);
        }
        return stub.fetch("https://party/internal/join", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ name: cleanName(body.name) }),
        });
      }
      // ws
      if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
        return json({ ok: false, error: "websocket upgrade required" }, 426);
      }
      const inner = new URL("https://party/internal/ws");
      inner.search = url.search;
      return stub.fetch(new Request(inner, request));
    }

    return json({ ok: false, error: "not found" }, 404);
  },
};

export class PartyRoom {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.party = null;
    this.state.blockConcurrencyWhile(async () => {
      this.party = (await this.state.storage.get("party")) ?? null;
    });
  }

  // ---- persistence / views -------------------------------------------------

  async save() {
    if (this.party) await this.state.storage.put("party", this.party);
  }

  connectedIds() {
    const ids = new Set();
    for (const ws of this.state.getWebSockets()) {
      const att = ws.deserializeAttachment();
      if (att?.memberId) ids.add(att.memberId);
    }
    return ids;
  }

  publicMembers() {
    const connected = this.connectedIds();
    return this.party.members.map((m) => ({
      id: m.id,
      name: m.name,
      host: m.id === this.party.hostId,
      connected: connected.has(m.id),
    }));
  }

  publicState() {
    const p = this.party.playback;
    return {
      track: p.track,
      queue: p.queue,
      positionMs: p.positionMs,
      anchorMs: p.anchorMs,
      playing: p.playing,
      seq: p.seq,
    };
  }

  send(ws, obj) {
    try {
      ws.send(JSON.stringify(obj));
    } catch {
      // Socket already gone; close handler / alarm will clean up.
    }
  }

  broadcast(obj) {
    const text = JSON.stringify(obj);
    for (const ws of this.state.getWebSockets()) {
      try {
        ws.send(text);
      } catch {
        // ignore dead sockets
      }
    }
  }

  broadcastState(by, action = null) {
    this.broadcast({ type: "state", state: this.publicState(), serverNow: Date.now(), by, action });
  }

  broadcastMembers() {
    this.broadcast({
      type: "members",
      members: this.publicMembers(),
      hostId: this.party.hostId,
      hostOnly: this.party.hostOnly,
      serverNow: Date.now(),
    });
  }

  async scheduleAlarm() {
    const current = await this.state.storage.getAlarm();
    const wanted = Date.now() + HEARTBEAT_MS;
    if (current === null || current > wanted) await this.state.storage.setAlarm(wanted);
  }

  // ---- membership lifecycle ------------------------------------------------

  // Removes members disconnected past the grace period. Returns true if the
  // party still exists afterwards.
  async cleanupExpired(now) {
    if (!this.party) return false;
    const connected = this.connectedIds();
    const before = this.party.members.length;
    this.party.members = this.party.members.filter((m) => {
      if (connected.has(m.id)) return true;
      const since = m.disconnectedAt ?? m.joinedAt;
      return now - since <= GRACE_MS;
    });
    if (this.party.members.length === before) return true;
    if (this.party.members.length === 0) {
      await this.endParty();
      return false;
    }
    if (!this.party.members.some((m) => m.id === this.party.hostId)) {
      // Host transfers to the oldest remaining member.
      const oldest = [...this.party.members].sort((a, b) => a.joinedAt - b.joinedAt)[0];
      this.party.hostId = oldest.id;
    }
    await this.save();
    this.broadcastMembers();
    return true;
  }

  async endParty() {
    this.broadcast({ type: "ended" });
    for (const ws of this.state.getWebSockets()) {
      try {
        ws.close(1000, "party ended");
      } catch {
        // ignore
      }
    }
    this.party = null;
    await this.state.storage.deleteAll();
  }

  async removeMember(memberId) {
    if (!this.party) return;
    this.party.members = this.party.members.filter((m) => m.id !== memberId);
    if (this.party.members.length === 0) {
      await this.endParty();
      return;
    }
    if (this.party.hostId === memberId) {
      const oldest = [...this.party.members].sort((a, b) => a.joinedAt - b.joinedAt)[0];
      this.party.hostId = oldest.id;
    }
    await this.save();
    this.broadcastMembers();
  }

  newMember(name, now) {
    return {
      id: crypto.randomUUID(),
      name,
      token: randomToken(),
      joinedAt: now,
      // Grace clock runs from join until the first socket connects.
      disconnectedAt: now,
    };
  }

  // ---- HTTP (internal, called by the Worker) -------------------------------

  async fetch(request) {
    const url = new URL(request.url);
    const now = Date.now();

    if (url.pathname === "/internal/create" && request.method === "POST") {
      const body = await request.json().catch(() => ({}));
      if (this.party) {
        // A live (or in-grace) party already owns this code.
        if (await this.cleanupExpired(now)) {
          return json({ ok: false, error: "code taken" }, 409);
        }
      }
      const host = this.newMember(cleanName(body.name), now);
      this.party = {
        code: String(body.code || ""),
        hostId: host.id,
        hostOnly: body.hostOnly === true,
        createdAt: now,
        members: [host],
        playback: { track: null, queue: [], history: [], positionMs: 0, anchorMs: now, playing: false, seq: 0 },
      };
      await this.save();
      await this.scheduleAlarm();
      return json({ ok: true, code: this.party.code, memberId: host.id, token: host.token, host: true });
    }

    if (url.pathname === "/internal/join" && request.method === "POST") {
      const body = await request.json().catch(() => ({}));
      if (!this.party || !(await this.cleanupExpired(now))) {
        return json({ ok: false, error: "party not found" }, 404);
      }
      if (this.party.members.length >= MAX_MEMBERS) {
        return json({ ok: false, error: "party full" }, 409);
      }
      const member = this.newMember(cleanName(body.name), now);
      this.party.members.push(member);
      await this.save();
      await this.scheduleAlarm();
      this.broadcastMembers();
      return json({ ok: true, code: this.party.code, memberId: member.id, token: member.token, host: false });
    }

    if (url.pathname === "/internal/ws") {
      if (!this.party || !(await this.cleanupExpired(now))) {
        return json({ ok: false, error: "party not found" }, 404);
      }
      const memberId = url.searchParams.get("member") || "";
      const token = url.searchParams.get("token") || "";
      const member = this.party.members.find((m) => m.id === memberId && m.token === token);
      if (!member) return json({ ok: false, error: "unauthorized" }, 401);

      const pair = new WebSocketPair();
      const [client, server] = Object.values(pair);
      this.state.acceptWebSocket(server);
      server.serializeAttachment({ memberId: member.id });
      member.disconnectedAt = null;
      await this.save();
      await this.scheduleAlarm();

      this.send(server, {
        type: "welcome",
        you: member.id,
        memberId: member.id,
        hostId: this.party.hostId,
        hostOnly: this.party.hostOnly,
        members: this.publicMembers(),
        state: this.publicState(),
        serverNow: Date.now(),
      });
      this.broadcastMembers();
      return new Response(null, { status: 101, webSocket: client });
    }

    return json({ ok: false, error: "not found" }, 404);
  }

  // ---- playback ------------------------------------------------------------

  computedPosition(now) {
    const p = this.party.playback;
    if (!p.track) return 0;
    let pos = p.positionMs;
    if (p.playing) pos += Math.max(0, now - p.anchorMs);
    const durationMs = p.track.seconds > 0 ? p.track.seconds * 1000 : Infinity;
    return Math.max(0, Math.min(pos, durationMs));
  }

  clampPosition(value, now) {
    const p = this.party.playback;
    const durationMs = p.track && p.track.seconds > 0 ? p.track.seconds * 1000 : Infinity;
    const target = Number.isFinite(Number(value)) ? Number(value) : this.computedPosition(now);
    return Math.max(0, Math.min(Math.round(target), durationMs));
  }

  pushHistory(track) {
    if (!track) return;
    const history = this.party.playback.history;
    history.push(track);
    while (history.length > MAX_HISTORY) history.shift();
  }

  // Applies a control action. Returns an error string, or null on success.
  applyControl(member, msg, now) {
    const p = this.party.playback;
    const action = msg.action;
    const isHost = member.id === this.party.hostId;

    if (action === "hostOnly") {
      if (!isHost) return "only the host can change host-only mode";
      this.party.hostOnly = msg.hostOnly === true;
      return null;
    }
    if (this.party.hostOnly && !isHost) return "host-only mode: only the host can control playback";

    switch (action) {
      case "play": {
        if (!p.track) return "no track";
        p.positionMs = msg.positionMs === undefined ? this.computedPosition(now) : this.clampPosition(msg.positionMs, now);
        p.anchorMs = now + ANCHOR_LEAD_MS;
        p.playing = true;
        return null;
      }
      case "pause": {
        // The sender paused at its own position; freezing at the computed
        // position instead adds the network delay and makes every phone
        // (sender included) jump forward to meet it.
        p.positionMs = msg.positionMs === undefined ? this.computedPosition(now) : this.clampPosition(msg.positionMs, now);
        p.anchorMs = now;
        p.playing = false;
        return null;
      }
      case "seek": {
        if (!p.track) return "no track";
        p.positionMs = this.clampPosition(msg.positionMs, now);
        // The lead-in only makes sense while playing; a paused seek lands now.
        p.anchorMs = p.playing ? now + ANCHOR_LEAD_MS : now;
        return null;
      }
      case "track": {
        const track = cleanTrack(msg.track);
        if (!track) return "invalid track";
        const queue = cleanQueue(msg.queue);
        // Both phones auto-advance to the same next song and both announce
        // it; the second announcement must not restart it for everyone. Only
        // a true duplicate is dropped: re-tapping the same song to restart
        // it (position far from where the party is, or play state flipped)
        // is a real track change and must broadcast at once.
        const wantedPos = Number.isFinite(Number(msg.positionMs)) ? Number(msg.positionMs) : 0;
        if (p.track && p.track.id === track.id &&
            p.queue.map((t) => t.id).join(",") === queue.map((t) => t.id).join(",") &&
            p.playing === (msg.playing !== false) &&
            Math.abs(wantedPos - this.computedPosition(now)) <= 2_000) return "__noop";
        this.pushHistory(p.track);
        p.track = track;
        p.queue = queue;
        // Position and playing ride along, so a song picked mid-way or while
        // paused lands there instead of starting at 0 playing.
        const durationMs = track.seconds > 0 ? track.seconds * 1000 : Infinity;
        p.positionMs = Math.max(0, Math.min(Math.round(wantedPos), durationMs));
        p.playing = msg.playing !== false;
        p.anchorMs = p.playing ? now + ANCHOR_LEAD_MS : now;
        return null;
      }
      case "queue": {
        p.queue = cleanQueue(msg.queue);
        return null;
      }
      case "next": {
        if (p.queue.length === 0) {
          // Nothing upcoming: pause at the end of the current track.
          p.positionMs = p.track && p.track.seconds > 0 ? p.track.seconds * 1000 : this.computedPosition(now);
          p.anchorMs = now;
          p.playing = false;
          return null;
        }
        this.pushHistory(p.track);
        p.track = p.queue.shift();
        p.positionMs = 0;
        p.anchorMs = now + ANCHOR_LEAD_MS;
        p.playing = true;
        return null;
      }
      case "prev": {
        if (p.history.length === 0) {
          if (!p.track) return "no track";
          p.positionMs = 0;
          p.anchorMs = now + ANCHOR_LEAD_MS;
          p.playing = true;
          return null;
        }
        if (p.track) {
          p.queue.unshift(p.track);
          p.queue = p.queue.slice(0, MAX_QUEUE);
        }
        p.track = p.history.pop();
        p.positionMs = 0;
        p.anchorMs = now + ANCHOR_LEAD_MS;
        p.playing = true;
        return null;
      }
      default:
        return "unknown action";
    }
  }

  // ---- WebSocket (hibernation API) -----------------------------------------

  async webSocketMessage(ws, message) {
    if (!this.party) {
      this.send(ws, { type: "ended" });
      try { ws.close(1000, "party ended"); } catch { /* ignore */ }
      return;
    }
    const memberId = ws.deserializeAttachment()?.memberId;
    const member = this.party.members.find((m) => m.id === memberId);
    if (!member) {
      this.send(ws, { type: "error", error: "not a member" });
      try { ws.close(1008, "not a member"); } catch { /* ignore */ }
      return;
    }

    let msg;
    try {
      msg = JSON.parse(typeof message === "string" ? message : new TextDecoder().decode(message));
    } catch {
      this.send(ws, { type: "error", error: "invalid json" });
      return;
    }

    const now = Date.now();
    if (msg.type === "ping") {
      this.send(ws, { type: "pong", t0: msg.t0 ?? null, serverNow: now });
      return;
    }
    if (msg.type === "leave") {
      // Remove first (broadcasts to the rest), then close this socket.
      await this.removeMember(member.id);
      try { ws.close(1000, "left"); } catch { /* ignore */ }
      return;
    }
    if (msg.type === "control") {
      const error = this.applyControl(member, msg, now);
      if (error === "__noop") return; // duplicate announcement; no seq bump, no restart
      if (error) {
        this.send(ws, { type: "error", error });
        return;
      }
      this.party.playback.seq += 1;
      // Broadcast first, persist after: listeners start loading the new
      // song (or start at the anchor) without waiting on storage. The
      // anchor is already fixed, so a late save changes nothing they hear.
      this.broadcastState(member.id, msg.action);
      if (msg.action === "hostOnly") this.broadcastMembers();
      await this.save();
      return;
    }
    this.send(ws, { type: "error", error: "unknown message type" });
  }

  async markDisconnected(ws) {
    if (!this.party) return;
    const memberId = ws.deserializeAttachment()?.memberId;
    if (!memberId) return;
    const stillConnected = this.state
      .getWebSockets()
      .some((other) => other !== ws && other.deserializeAttachment()?.memberId === memberId);
    if (stillConnected) return;
    const member = this.party.members.find((m) => m.id === memberId);
    if (!member) return;
    member.disconnectedAt = Date.now();
    await this.save();
    await this.scheduleAlarm();
    this.broadcastMembers();
  }

  async webSocketClose(ws) {
    await this.markDisconnected(ws);
  }

  async webSocketError(ws) {
    await this.markDisconnected(ws);
  }

  // ---- heartbeat / cleanup ---------------------------------------------------

  async alarm() {
    if (!this.party) return;
    const now = Date.now();
    if (!(await this.cleanupExpired(now))) return; // party ended and deleted
    if (this.state.getWebSockets().length > 0) {
      this.broadcast({ type: "state", state: this.publicState(), serverNow: now, by: null, action: null });
    }
    await this.state.storage.setAlarm(now + HEARTBEAT_MS);
  }
}
