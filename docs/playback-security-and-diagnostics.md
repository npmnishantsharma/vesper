# Playback access, sessions, and diagnostics

This document describes a safe way to handle provider playback decisions and
diagnostics in Afterglow. It records the boundaries the app should preserve; it
is not a guide to bypassing playback restrictions, verification, DRM, or account
denials.

Metrolist is useful as an architectural reference for separating shared catalog
and playback concerns from platform-specific player integrations. This document
does not reproduce any mechanism intended to evade a provider's access
controls. Provider authorization remains authoritative: if playback is denied
or requires protected playback the app must stop and explain the limitation.

## Security goals

The playback path should maintain these properties:

1. A response is used only for the account/session that requested it.
2. A provider denial is surfaced as a denial, not converted into a request under
   another identity.
3. Account credentials are scoped to the provider's account API and never sent
   to media hosts.
4. Protected media is not decrypted, transformed to avoid protection, or
   presented as ordinary playable audio.
5. Temporary signed media URLs and other secrets are not persisted or emitted
   to logs, crash reports, or analytics.
6. Retries recover transient transport failures only; they do not retry an
   authorization failure with different credentials or identity.

## Playback request flow

The current app has distinct catalog and audio responsibilities:

1. Catalog operations use [`InnerTubeClient.kt`](../app/src/main/java/com/afterglow/recordroom/InnerTubeClient.kt).
   The client can use the app-private YouTube Music session only after account
   connection is confirmed.
2. [`InnerTubeXAudioProvider.kt`](../app/src/main/java/com/afterglow/recordroom/InnerTubeXAudioProvider.kt)
   checks the provider's player response before resolving anonymous playback.
   For a connected account it uses a separate account-scoped player request.
   That connected-account path does not switch to the anonymous path if the
   response denies access.
3. The playback response is reduced to an allowed or rejected result. An
   allowed result must still pass stream validation before the player sees it.
4. [`RemoteAudio.kt`](../app/src/main/java/com/afterglow/recordroom/RemoteAudio.kt)
   holds short-lived stream state in memory and invalidates it when the session
   revision changes.
5. [`RemoteMediaSources.kt`](../app/src/main/java/com/afterglow/recordroom/RemoteMediaSources.kt)
   validates media destinations and serves the supported transport to Media3.
6. [`PlaybackService.kt`](../app/src/main/java/com/afterglow/recordroom/PlaybackService.kt)
   owns player lifecycle and limits re-preparation to recoverable transport
   failures.

Keep the authorization result and transport result separate. A valid HTTP
response, a parseable format list, or a supported MIME type is not by itself
proof that the provider authorized playback.

## Account and session handling

### Explicit connection and revocation

- Use the app's account connection state as the gate for account-authenticated
  requests. Do not treat the mere presence of cookies as consent to use them.
- Obtain credentials from the app's own protected session store. Do not ask
  users to paste browser cookies, passwords, or authorization headers into the
  app.
- On disconnect, invalidate the session and advance its revision. Clear
  account-scoped in-memory caches and prevent pending work from publishing
  results.
- Do not write session cookies, authorization headers, signed URLs, or derived
  authentication material into the database, preferences, backups, logs, or
  diagnostics.

### Bind work to a session snapshot

Any asynchronous request that depends on an account should capture the current
session revision when it starts. Before accepting its response, caching a
result, or opening media, verify that:

- the account is still connected;
- the revision is unchanged; and
- the result still belongs to the currently selected track and playback
  generation.

If any check fails, discard the stale result and require a fresh user action.
This prevents a response started under an old account from being reused after
account switching or disconnecting.

### No silent identity downgrade

An anonymous session may be used when the user is not connected, if that is an
explicitly supported app mode. It is not a recovery path for an authenticated
request that returned a denial, sign-in requirement, or account restriction.
Keep those cases distinct in both control flow and UI:

- **Not connected:** offer sign-in or the app's documented signed-out
  experience.
- **Connected, but access denied:** preserve that denial and report that the
  account or provider did not authorize playback.
- **Session changed or expired:** ask the user to reconnect or retry after
  reconnection; do not replay the request as another identity.

Do not silently change accounts, client identities, or credential sources to
make a rejected request succeed.

## Provider access decisions

Treat the provider's playability result as a policy decision. Convert it into a
small internal set of outcomes and user-safe messages, for example:

| Outcome | Expected behavior |
| --- | --- |
| Allowed and supported | Continue to stream validation. |
| Sign-in required | Explain that sign-in is required; do not retry anonymously as a way to evade the denial. |
| Age, region, account, or entitlement restriction | Stop and explain the restriction at a high level. |
| Unavailable, private, or removed | Stop and offer another track or a normal retry if the provider indicates a temporary condition. |
| Unknown or malformed status | Fail closed; do not infer authorization from the presence of media fields. |
| Protected playback required | Stop; do not attempt to extract or decode protected media outside a compliant DRM path. |

Keep response parsing bounded and defensive. Use recognized status values for
the decision; do not display or log arbitrary raw provider response text. A
sanitized explanation may be shown locally, but it should be length-limited and
must not contain links, credentials, or opaque tokens.

## Protected media and DRM

The native audio path supports clear audio formats only. If the provider marks
a format as protected, or the app cannot establish that the returned stream is
an allowed clear format, fail with a specific “protected playback required” or
“unsupported playback” result.

Do not:

- remove or ignore DRM indicators to make a format look clear;
- extract keys, license responses, or protected media payloads;
- pass a protected stream to a decoder that is not part of an authorized DRM
  implementation; or
- fall back to another client or identity to obtain an unprotected version
  after a protected-playback decision.

If a future product requirement needs protected playback, integrate a supported
DRM implementation through the platform's documented licensing and player
interfaces. Keep that implementation separate from the clear-audio path and
review the provider's terms and distribution requirements first.

## Media URL and credential boundaries

Treat a resolved media URL as a temporary bearer secret. Even when it contains
no visible credential, its query or path may grant access until it expires.

- Accept only HTTPS URLs on the narrowly required media host allowlist and
  expected ports and paths. Reject user-info, unexpected schemes, and
  unexpected destinations.
- Keep account cookies and authorization headers on the provider API request.
  Do not attach them to CDN requests or follow redirects with credentials.
- Use an explicit allowlist of non-sensitive media headers rather than copying
  arbitrary provider response headers.
- Keep signed URLs only in bounded in-memory cache entries with short
  expirations. Clear them on account/session changes and when playback is
  released.
- Do not put temporary media URLs in player-facing metadata, persisted queue
  state, saved state, crash records, or support bundles.
- Validate the URL again immediately before opening it, including URLs
  referenced from an HLS playlist.

The app's `safeMediaHeaders`, stream validation, session-revision checks, and
`redactedStreamUrl` are the relevant local patterns; preserve those boundaries
when modifying the resolver or data sources.

## Failure classification and retry policy

Use typed failures or stable error categories rather than matching arbitrary
exception messages throughout the player.

| Failure class | Retry policy |
| --- | --- |
| Provider access denied, sign-in required, account restriction, or protected media | Do not automatically retry or switch identity. Show the user-safe reason. |
| Account revision changed | Cancel/discard the in-flight work. Retry only after the current session is re-established. |
| Expired or rejected temporary media URL | Re-resolve under the same still-valid authorization context, with a bounded attempt count. |
| Transient network interruption or server failure | A bounded retry or source re-preparation may be appropriate. Preserve the same track and session. |
| Invalid URL, unsupported format, or unknown status | Fail closed; do not retry with less restrictive validation. |

The current service excludes `RemoteAudioUnavailable` from automatic
re-preparation. `canReprepareMedia` is intended for transport failures, not
provider access denials. Keep this distinction if retry logic changes; a retry
must not turn a policy denial into a different authorization attempt.

## Logging and telemetry

### Safe event shape

Prefer structured events made from an allowlist:

- component, such as `playback` or `catalog`;
- fixed operation name, such as `resolve_start` or `player_error`;
- stable failure category;
- numeric HTTP or player error code, where useful;
- app and platform version; and
- a small number of project-only stack frames.

Do not include:

- full signed URLs, URL query strings, HLS manifests, or request/response bodies;
- cookies, authorization headers, visitor data, tokens, signatures, or API
  keys;
- track IDs, playlist IDs, account names, email addresses, or search terms;
- arbitrary exception messages or raw provider status payloads; or
- filesystem paths or other user data.

The debug playback log should use fixed event names and allowlisted scalar
metadata. `ErrorReporter` should continue to serialize only its sanitized
schema. Do not expand telemetry by serializing a `Throwable`, request object,
stream object, or raw response.

### Redacting URLs

Do not log a URL and then rely on a generic regular expression to remove secrets.
Parse and validate it first, then emit only the validated host, a fixed endpoint
label, and an indication that a query was present. Never emit query values or
the original path when that path may carry credentials.

Redaction should happen at the logging boundary, before the value reaches
Logcat, persistent reports, or a remote receiver. A safe logger is not a reason
to retain the original value elsewhere.

### Receiver safety

The debug reporter is developer tooling, not a production analytics service.
Keep it debug-only, bounded, and private. Do not expose an unauthenticated
diagnostics endpoint publicly. If reports are sent to a different receiver,
review its access control, transport, retention, and deletion policy before
changing the endpoint.

## Tests and review checklist

When modifying these paths, extend the existing focused tests where appropriate
and verify the following behaviors:

- An account-denied player response stays denied and is not retried as
  anonymous.
- A disconnected session does not send account headers.
- A response started before account switching cannot populate the cache or
  start playback afterward.
- Account headers are rejected for non-provider origins and are not forwarded
  to media hosts or redirects.
- Unsupported schemes, hosts, ports, paths, and malformed URLs are rejected.
- A protected format returns a refusal rather than a playable stream.
- An access denial does not trigger transport re-preparation; transient media
  failures remain eligible for the documented bounded recovery.
- Logs and diagnostic payloads do not contain a test cookie, authorization
  value, signed query parameter, track identifier, or raw exception message.
- Redacted URL logs retain only the expected host and fixed endpoint label.

Review the resulting diff and a representative debug log. Never use a real
account cookie or production signed URL as a test fixture.

## Code map

| Concern | Afterglow source |
| --- | --- |
| App-private account session and provider-origin headers | [`YouTubeAccount.kt`](../app/src/main/java/com/afterglow/recordroom/YouTubeAccount.kt), [`InnerTubeClient.kt`](../app/src/main/java/com/afterglow/recordroom/InnerTubeClient.kt) |
| Playback access decision and account/anonymous separation | [`InnerTubeXAudioProvider.kt`](../app/src/main/java/com/afterglow/recordroom/InnerTubeXAudioProvider.kt) |
| Stream allowlist, temporary cache, header filtering, URL redaction, retry classification | [`RemoteAudio.kt`](../app/src/main/java/com/afterglow/recordroom/RemoteAudio.kt) |
| Media source validation and credential separation | [`RemoteMediaSources.kt`](../app/src/main/java/com/afterglow/recordroom/RemoteMediaSources.kt) |
| Player lifecycle and bounded transport recovery | [`PlaybackService.kt`](../app/src/main/java/com/afterglow/recordroom/PlaybackService.kt) |
| Debug-only sanitized diagnostics | [`ErrorReporter.kt`](../app/src/main/java/com/afterglow/recordroom/ErrorReporter.kt) |
| User-facing playback state and failure handling | [`RoomModel.kt`](../app/src/main/java/com/afterglow/recordroom/RoomModel.kt) |
