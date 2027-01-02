# Shirabe Party (Listen Together server)

Cloudflare Worker + Durable Object that syncs playback for a small party
(max 5 members). One `PartyRoom` Durable Object per party code; state and
members persist in DO storage, sockets use the hibernation API.

Live URL: `https://shirabe-party.sahalikhon-official.workers.dev`

## HTTP

- `POST /party/create` — body `{name, hostOnly?}` →
  `200 {ok, code, memberId, token, host: true}`.
  `code` is 6 chars from an unambiguous A–Z/2–9 alphabet (no I, L, O, 0, 1).
- `POST /party/{code}/join` — body `{name}` →
  `200 {ok, code, memberId, token, host: false}`;
  `404` if the party does not exist or has ended, `409` if full
  (5 members, including disconnected members still in their grace period).
- `GET /party/{code}/ws?member=ID&token=T` — WebSocket upgrade.
  `401` for a bad member/token, `404` for an unknown party.
- `GET /` — health check `{ok: true, service: "shirabe-party"}`.

CORS is open (`*`) for the POST endpoints. Errors are JSON
`{ok: false, error}`. Names and tokens are never logged.

## WebSocket messages

Server → client (JSON):

- `{type:"welcome", you, memberId, hostId, hostOnly, members, state, serverNow}`
  (`you` and `memberId` are both your member id)
- `{type:"state", state, serverNow, by, action}` — after every control
  action, and as a heartbeat every 5s while sockets are connected
  (`by: null`, `action: null` then). `action` names the control that caused
  the state, so `queue`/`hostOnly` states do not re-sync playback.
- `{type:"members", members, hostId, hostOnly, serverNow}`
- `{type:"pong", t0, serverNow}`
- `{type:"error", error}` — sent only to the socket that caused it
- `{type:"ended"}` — the party is over; the socket is closed

`members` is `[{id, name, host, connected}]`.

`state` is:

```json
{
  "track": {"id","title","artist","art","seconds","source"} | null,
  "queue": [track, ...],          // upcoming, max 25
  "positionMs": 0,                // playback position AT anchorMs
  "anchorMs": 0,                  // server epoch ms
  "playing": false,
  "seq": 0                        // increments on every control action
}
```

Current position at server time `t` is
`positionMs + (playing ? max(0, t - anchorMs) : 0)`, clamped to the track
duration. Use `ping`/`pong` to estimate the offset between the device clock
and `serverNow`.

Client → server (JSON):

- `{type:"ping", t0}`
- `{type:"control", action, positionMs?, track?, queue?, hostOnly?}` where
  `action` is `play | pause | seek | next | prev | track | queue | hostOnly`
- `{type:"leave"}`

## Control semantics

- `play` / `next` / `prev`, and `seek` / `track` while playing, anchor at
  `serverNow + 350ms` with the target position, so every client can start
  together. Paused `seek`/`track` anchor at `serverNow`.
  `play` uses `positionMs` if given, otherwise the current computed position.
  `seek` keeps the current playing/paused state.
- `pause` freezes at `positionMs` if given (the sender's own pause point),
  otherwise at the computed position now (`anchorMs = serverNow`).
- `track` sets the track plus the upcoming `queue`, starts at `positionMs`
  (default 0) playing unless `playing: false`, and pushes the previous track
  onto history. Re-announcing the current track with the same queue is a
  no-op (no `seq` bump), so two phones auto-advancing together do not
  restart the song.
- `next` pushes the current track to history and shifts the queue; with an
  empty queue it pauses at the end of the current track.
- `prev` pops history and unshifts the current track back onto the queue;
  with empty history it restarts the current track.
- `queue` replaces only the upcoming queue.
- `hostOnly` toggles host-only control; only the host can change it.
  While `hostOnly` is on, non-host control actions get an `error` reply
  (`ping` and `leave` always work). Otherwise anyone can control.

Track fields are validated/sanitized server-side: length caps on
`id`/`title`/`artist`/`art`, `seconds` clamped to 0–86400, `art` must be an
http(s) URL or empty, and `source` must be `"YouTube"` or `"Archive"`
(case-insensitive on input, stored canonical). Invalid queue entries are
dropped; an invalid `track` action is rejected with an error.

## Membership lifecycle

- A disconnected member keeps their seat for 45s (reconnect with the same
  `member`/`token` to resume). After that they are removed; if they were the
  host, host transfers to the oldest remaining member. When the last member
  leaves or expires, the party ends and its storage is deleted.
- `leave` removes the member immediately (same host-transfer rule).

## Deploy

With Wrangler: `wrangler deploy` from this folder. The Worker is named
`shirabe-party`, binds the Durable Object namespace as `PARTY`
(class `PartyRoom`, SQLite migration tag `v1`), and is published on
workers.dev. This is separate from the `shirabe-stats` Worker — do not
touch that one.
