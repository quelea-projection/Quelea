# Remote v2 network security

For endpoints and client examples, see the [remote v2 API reference](remote-v2-api.md).

Remote v2 is intended for a trusted local network. Its HTTP and WebSocket
connections are not encrypted. Someone who can observe network traffic may
capture a pairing token and use the permissions of that device, including
control of Quelea. Pairing limits which devices receive tokens; it does not
protect the tokens or commands from network observers. Avoid public or shared
networks and do not expose the server directly to the internet. Revoke a device
in Server Settings if its token may have been exposed.

Revocation is only reported as successful once the updated device list is
saved. If saving fails, the device remains paired and can still connect; check
storage permissions and free space, then retry revocation. The API reports this
as HTTP 503 `revocation_not_saved`.

The older remote control is a separate server with its own settings. Enabling
v2 pairing does not protect the older remote; disable it separately if it is
not needed. Public lyrics endpoints, when enabled, do not require pairing.

JSON and other non-upload API request bodies are limited to 256 KiB, including
chunked requests and requests to pairing endpoints. Larger bodies receive HTTP
413 `request_too_large`. Streamed library uploads have separate per-kind size
limits. The server bounds event and WebSocket send queues; if a client falls
behind or the event dispatcher overflows, affected clients are disconnected
with WebSocket code 1013. Reconnect and use the new snapshot to recover.
