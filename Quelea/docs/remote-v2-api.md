# Remote control v2 API

This is the consumer reference for the v2 API implemented by this branch. The
feature is **beta** and disabled by default. Enable Remote Control v2 under
Settings → Server and restart Quelea. The default port is `1113`; examples use
`http://quelea-host:1113/api/v2`. Replace the host and port with those shown by
Quelea. The v1 remote is a separate service.

Connections use unencrypted HTTP and WebSocket. Use a trusted LAN: observers
can capture tokens and commands. Public endpoints expose the live display to
anyone on the network when Mobile Lyrics is enabled. See
[network security](remote-v2-network.md) and
[command retries](remote-v2-command-retries.md).

Requests and responses are JSON with UTF-8 except image responses and uploads.
Send `Content-Type: application/json` for JSON bodies. Non-upload bodies are
limited to 256 KiB. Paths below are relative to `/api/v2`; percent-encode query
values and path components. Successful JSON responses have status 200. JSON
null fields are included. Section indices and positions in the schedule are
zero-based; `-1` indicates no selected section. Item IDs are opaque and last
only for the current Quelea session; they identify schedule occurrences.
Non-null integer fields in JSON request bodies must be numbers representing whole
values within their supported range; fractional values, overflow and quoted
numbers are rejected.
Item types are `song`, `bible`, `presentation`, `pdf`, `images` (an image
group), `image`, `video`, `audio`, `timer`, `web` and `other`, or null when
nothing is live.

## Finding Quelea on the network

When remote v2 is running and a network address is available, Quelea attempts
to advertise the DNS-SD service `_quelea._tcp.local.`. Resolve the service
to obtain its host and HTTP port. The instance name is normally
`Quelea (hostname)`, or `Quelea` if no usable host name is available. Its TXT
record contains these fields:

| Field | Meaning |
| --- | --- |
| `v` | API version, currently `2`. |
| `path` | API base path, currently `/api/v2`. |
| `tls` | `1` if TLS is available, otherwise `0`. The current server advertises `0`. |
| `tp` | TLS port, present only if TLS is available. |
| `quelea` | Quelea version. |
| `addr` | Advertised IPv4 address, present when an IPv4 address is used. |

Discovery may be unavailable when multicast is blocked or an announcement
cannot be made. Allow users to enter the host and port shown in Quelea.

## Authentication and pairing

`GET /info` requires no token and returns `api`, `quelea`, `tls`, `pairing`
(whether a code is currently open) and `publicEnabled`. Pairing is separate
from the legacy remote password. A paired device has `view` or `control`
scope; control includes view. Send the token on protected REST requests as
`Authorization: Bearer <token>`. Keep it private and store it securely.

**Code pairing:** in Quelea's server settings, choose “Pair new device” and
select the desired scope. `POST /pair` with
`{"name":"Phone","platform":"android","code":"ABC234"}` returns
`{"deviceId":"d_…","name":"Phone","token":"…","scope":"control"}`.
The platform is optional. A code works once, expires after two minutes and is
closed after five wrong attempts. If storage fails, the response is 503
`pairing_not_saved`, the device is not paired and the code is consumed. Fix
the storage problem and open a new code before retrying.

**Approval pairing:** `POST /pair/requests` with
`{"name":"Phone","platform":"android"}` returns a response such as `{ "id": "…",
"expiresIn": 59 }`. `expiresIn` is the remaining time in whole seconds, so
use the returned value rather than assuming it is always 60. Poll
`GET /pair/requests/{id}` for `{ "status":
"pending|approved|denied|expired|storage_error|cancel_failed", "device": … }`. On approval, `device`
has the same fields as code pairing; the token is returned only once. The
operator chooses the scope in Quelea. `DELETE /pair/requests/{id}` cancels a
request. One request can wait at a time. A denial temporarily blocks further
requests from that address. `storage_error` means the device was not paired;
it remains available to poll until the answer expires, so a lost response can
be retried. Fix the storage problem and create a new pairing request.
`cancel_failed` means a cancellation could not revoke an approved device.
No token is returned. Fix the storage problem and retry the DELETE request.

`DELETE /devices/me` requires a view or control token and revokes that device;
its response is `{ "revoked": "d_…" }`. On `revocation_not_saved`, the
device remains paired: correct the storage problem and retry.

## Reading live state

All endpoints in this section require at least view scope.

| Method and path | Response |
| --- | --- |
| `GET /state` | Current `LiveState`, described below. |
| `GET /schedule` | `{revision, items}`; each item has `{id, type, title, live, preview}`. |
| `GET /live/sections` | `{itemId, sectionIndex, sectionsVersion, sections}`; each section has `{title, lines, chordLines, chorded}`. |
| `GET /schedule/items/{id}/slides/{index}.png` | PNG for a presentation, PDF or image group slide. |

`LiveState` has `{itemId, title, itemType, sectionIndex, sectionCount, logo,
black, clear, canClear, recording, scheduleRevision, media}`. `media` is null
or `{kind, playing, loop, position, seekable}`: kind is `video`, `audio`
or `timer`, position is a fraction from 0 to 1, and loop/position can be null
for timers. Seekable is true after playback starts, including while paused,
and false after stopping or for a timer.
`chorded` is null or an array of `{text, chords:[{at, chord}]}`; `at` is a
character offset in the line. `chordLines` can be null.

## Live control

These routes require control scope and return the resulting `LiveState`.

| Method and path | Body / action |
| --- | --- |
| `POST /live/next`, `POST /live/prev` | Next / previous section. |
| `POST /live/item/next`, `POST /live/item/prev` | Move to the adjacent schedule item. Moving past either end returns the current state and preserves the live slide. If no schedule item is live, either command starts with the first item in a nonempty schedule. |
| `POST /live/section` | `{ "itemId": "it_…", "sectionsVersion": "…", "index": 0 }` selects a section of the named live item. |
| `POST /schedule/items/{id}/live` | Put an item live. |
| `PUT /live/screen` | Any of `{ "logo": true, "black": false, "clear": false }`; omitted or null fields are unchanged. |
| `PUT /recording` | `{ "recording": true }`. Starting without a configured recordings folder returns 409 `recording_path_required`. |
| `POST /live/media/play`, `POST /live/media/pause`, `POST /live/media/stop` | Supply `{ "itemId": "<current-item-id>" }` to control that live video, audio or timer. |
| `PUT /live/media` | `{ "itemId": "<current-item-id>", "position": 0.5, "loop": true }`; position and loop may be omitted. Timers cannot seek or loop. Media commands require the current live item ID and return 409 `live_item_changed` if it has changed. A seek while stopped returns 409 `media_not_seekable` and changes neither position nor loop. |
| `PUT /live/theme` | `{ "name": "Theme name" }`. |

For a section selection, use the `itemId` and opaque `sectionsVersion` from
the same sections response. If the item or its displayed sections have changed, the
command is refused with 409 `live_item_changed` or `live_sections_changed`;
refresh the live state and sections before allowing another selection. Both
values are required and checked when the command executes.

For media commands, replace `<current-item-id>` with the live `itemId` from
`GET /state` or the latest `live.item` event. IDs are opaque and change between
Quelea sessions. Refresh the state if a command reports `live_item_changed`.

For example:

```sh
curl -X POST 'http://quelea-host:1113/api/v2/live/next' \
  -H 'Authorization: Bearer YOUR_TOKEN' -H 'Idempotency-Key: action_123'
```

## Schedule editing

These routes require control scope and return `{itemId, schedule}`, where
`schedule` is a fresh schedule snapshot. Optionally append `?ifRevision=N`
to reject a change with 409 `conflict` if the schedule changed since revision
`N`. Refresh the schedule and let the user decide what to do on conflict.

| Method and path | Body / action |
| --- | --- |
| `POST /schedule/items` | One of `{ "songId": 42 }`, `{ "bible": { "translation": "KJV", "reference": "John 3:16" } }`, `{ "image": "photo.jpg" }`, `{ "video": "intro.mp4" }`, `{ "document": "talk.pdf" }`, or `{ "url": "https://example.org" }`. |
| `DELETE /schedule/items/{id}` | Remove an occurrence. |
| `POST /schedule/items/{id}/move` | `{ "to": 0 }` moves it to the zero-based position. |
| `POST /schedule/items/{id}/transpose` | `{ "semitones": 2 }`, from -11 to 11; song items only. |

## Catalog and libraries

GET routes require view scope; POST and PUT routes require control scope.

| Method and path | Parameters and response |
| --- | --- |
| `GET /songs?q=…&limit=…` | Search; `q` required, limit defaults to 50 and is clamped to 1–200. Returns `[{id, title, author}]`. |
| `GET /songs/{id}` | `{id, title, author, sections, translations}`; translations are names. |
| `POST /songs` | `{title, lyrics, author?, ccli?, copyright?, key?}`; returns song details. Title and lyrics are required; lyrics max 20,000 characters, other fields max 200. |
| `GET /bible/translations` | `[{name, isDefault}]`. |
| `GET /bible/books?translation=…` | `[{name, chapters}]`. |
| `GET /bible/passage?translation=…&ref=…` | `{translation, location, verses:[{chapter, verse, text}]}`. |
| `GET /themes` | `[{name, builtIn}]`. |
| `GET /themes/thumb.png?name=…` | Theme thumbnail PNG. |
| `GET /library/{kind}` | `[{name, size}]`, where kind is `images`, `videos` or `documents`. |
| `GET /library/{kind}/thumb.png?name=…` | Image/video thumbnail PNG; document thumbnails are unavailable. |
| `PUT /library/{kind}?name=…` | Upload the raw file bytes, not JSON or multipart; returns `{name, size}`. |

Uploads are limited to 50 MiB for images, 4 GiB for videos and 300 MiB for
documents. Names must be plain filenames with supported extensions. Existing
files are not overwritten; Quelea chooses a numbered name when needed.

## Notices

`GET /notices` (view) returns `{notices, saved}`. Active entries have
`{id, text, timesLeft, color}`; `timesLeft` can be null for an indefinite
notice. Saved entries have `{text, times, color}`. `POST /notices` (control)
accepts `{ "text": "Welcome", "times": 1, "color": "#ffffff" }`;
`times` defaults to 1, accepts 0 for indefinite or 1–100, and color is optional.
Text is limited to 500 characters. Each active notice has its own ID, even
when its contents match another notice. `DELETE /notices/{id}` (control)
removes only the notice with that ID. A notice already scrolling finishes
its current pass. Both mutations return the updated notices object.

## Public lyrics

When Mobile Lyrics is enabled at server startup, these routes need no token;
otherwise they return 404.

| Method and path | Response |
| --- | --- |
| `GET /public/live` | `{title, itemType, sectionIndex, lines, chorded, translations, liveText, bible, logo, black, clear}`. `translations` maps language names to arrays of lines. `bible` is null or `{translation, location, book, verses:[{chapter, verse}]}`. |
| `GET /public/bible/translations` | The same translation list as the protected endpoint. |
| `GET /public/song-languages` | `[{name, songs}]`, ordered by usage. |
| `GET /public/bible/verses?translation=…&book=43&verses=3:16,3:17` | A passage object with the requested verses; book is its standard number. Up to 200 verse references. |

## WebSocket events

Connect to `ws://quelea-host:1113/api/v2/ws`. Within five seconds send
`{"type":"auth","token":"…"}`. The first message is
`{"type":"snapshot","seq":N,"data":{...LiveState...}}`; subsequent
messages have `{type, seq, data}`. Sequence numbers increase across events;
they can have gaps. Ignore duplicate or older sequence numbers. On reconnect,
use the new snapshot and refresh schedule, sections and other required data;
there is no event replay API. Send `{"type":"ping"}` to receive
`{"type":"pong"}`.

| Type | `data` fields |
| --- | --- |
| `live.item` | `itemId`, `title`, `itemType`, `sectionCount`, `canClear` |
| `live.section` | `itemId`, `index` |
| `live.sections` | `itemId`, `sectionsVersion`; discard and reload sections. |
| `live.screen` | `logo`, `black`, `clear` |
| `live.media` | `itemId`, `media` (position is not sent in events) |
| `live.text` | `text` |
| `schedule.changed` | `revision`; fetch `/schedule`. The revision also stays unchanged when only the preview marker changes. |
| `notices.changed` | `notices`; fetch `/notices` if saved notices are needed. |
| `recording` | `recording` |

`device.revoked` can be sent without a sequence before the connection closes.
Close codes include 4400 (bad or missing auth/message), 4401 (invalid or
revoked token), 1001 (server stopping), 1011 (server error) and 1013 (client
fell behind; reconnect for a snapshot). Browser WebSockets with an Origin are
accepted only when the origin host and port match the server; native clients
may omit Origin.

`/api/v2/public/ws` needs no auth when public lyrics are enabled. Its snapshot
contains the `/public/live` object, and it receives only `live.item`,
`live.section`, `live.sections`, `live.screen` and `live.text` events. Fetch
`/public/live` after item, section or sections changes to obtain current lyrics
and references.

## Errors and retries

Errors have `{ "error": { "code": "…", "message": "…" } }`. Common
statuses include 400 invalid input, 401 invalid token or wrong pairing code,
403 insufficient scope or pairing closed, 404 missing resource, 405 wrong
method, 409 live item, schedule or idempotency conflict, 413 body too large, 429 pairing
limited, 503 unavailable / unknown outcome, and 507 insufficient disk space.

A write timeout or lost connection does **not** prove a command failed. It
may still complete. For supported authenticated control mutations, use an
`Idempotency-Key` and retry the exact same request with the same key; check
current state before issuing a new command. Keys are in-memory and expire;
uploads, pairing and unpairing do not support them. See the full
[retry contract](remote-v2-command-retries.md) before implementing retries.
