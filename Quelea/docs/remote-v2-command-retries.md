# Remote v2 command retries

For endpoints and client examples, see the [remote v2 API reference](remote-v2-api.md).

An authenticated control client may send an `Idempotency-Key` header on a
mutating request. Use a unique value for each logical command: 1–128 ASCII
letters, digits, hyphens or underscores. To retry a request whose response was
lost, send the same key with exactly the same method, path, query and body.
The server associates keys with the paired device, so different devices may
independently use the same key.

The first request executes normally. A retry while it is still running returns
409 `command_in_progress`; once finished, a retry returns the recorded result
without executing it again. Reusing the key with a different request returns
409 `idempotency_conflict`. If the response was larger than 16 KiB, it is not
retained and a retry returns 503 `outcome_unknown` without rerunning the command.

Records are kept in server memory for 30 minutes after the command finishes,
and a running command is retained until it finishes. They do not survive a
server restart. After expiry or restart, the same key can execute again. If the
record store is full, a new keyed command returns 503 `idempotency_full` and
does not execute; existing records are not evicted early.

Pairing, unpairing, read-only requests and streamed library uploads do not
support this header and reject it. Uploads can be large, and a timed-out upload
may already have saved its file.

A mutating request may return 503 `outcome_unknown`: the action may already
have happened or may complete later. Check the current state before issuing a
new command. A retry with the same supported key will not repeat the action,
but can still return `outcome_unknown` if the original response was unavailable.
A timed-out read instead returns 503 `unavailable`. Network failures can also
leave a command's outcome unknown.

The bundled browser remote supplies keys for supported control commands and
warns about unknown outcomes; it does not automatically retry. A new click is a
new command with a new key.
