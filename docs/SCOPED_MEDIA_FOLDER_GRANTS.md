# Scoped media folder grants: owner picker integration checkpoint

The File-Manager app has an owner-only folder picker in Settings → Fleet, an internal Android tree adapter, and a grant registry. Local picker and preview do not expose files to the bridge or change legacy requests. Scoped opaque grant discovery is described below.

- The adapter admits only a `content://` Storage Access Framework tree URI for which Android currently grants exact read access. It does not retain the system permission beyond Android’s picker grant lifetime; it never takes persistent permission or releases grants another feature may own.
- Register a grant only in the local owner flow after an explicit picker result, with a paired, verified caller and exact bot/conversation identifiers. Never accept a tree URI in a transport request.
- The registry returns an opaque grant ID. Each lookup matches the caller package and configured signing certificate pin, bot, conversation, requested purpose, expiration, and current Android access. Grant revocation and loss of Android access invalidate that grant only.
- Picker-created grants are memory-only and expire after 15 minutes, loss of the Android grant, revocation in Settings, or app process restart. No URI or file name is shown in Settings. The picker requires DroidCommand’s configured signing pin to match the installed build before and after selection.
- Preparing an attachment does not authorize sending it. Retain the recipient-bound review and the receiving app's send approval.

Still required: pass the validated scope through the authenticated bridge for file access, check descendant IDs using the provider, and repeat grant checks before reading and before handing data back. Then add bounded transfer with reviewed recipient verification, audit records without raw paths, safe recovery, and real Android tests. Until those parts land, this is an local owner flow, not working remote media browsing.

## On-device Settings preview

The internal reader checks the exact grant before and after provider I/O. It asks Android’s
[DocumentsContract descendant check](https://developer.android.com/reference/android/provider/DocumentsContract#isChildDocument(android.content.ContentResolver,%20android.net.Uri,%20android.net.Uri))
to confirm containment of the current folder and each result. Android 26–28 do not provide this
API; reads are unavailable there. On newer Android versions, a provider’s negative or failed
proof never exposes that entry. The reader uses one bounded page with file names and opaque
folder handles, not exposed provider IDs, paths, URI strings, or file bytes.

Fleet Settings previews only the currently selected local grant. It shows metadata in a protected
dialog, clears the view on screen exit or revocation, cancels obsolete provider requests, and
rechecks active local grants while displayed. It uses a worker because Android’s synchronous
containment check cannot itself be interrupted. No bridge folder-listing method exists and no attachment bytes
are opened by the preview. Test coverage uses a synthetic provider, not any user's files. Real paired-device
providers, approved bridge delivery, and outbound review remain separate release gates.

## Internal bounded attachment preparation (2026-12-19)

The metadata reader can now mint an opaque, grant-bound file handle **only** if the
owner grant contains both `BROWSE_METADATA` and `PREPARE_REVIEWED_ATTACHMENT`.
The current Settings picker still registers browse-only grants; there is no new
UI or bridge operation exposing attachment bytes. The private preparation method
rejects folder handles, foreign grants, wrong callers/scopes, and rechecks access
and root/selected-parent containment before and after reading the exact SAF document.
Handle eviction/forget, expiry, revocation, Android access loss, or cancellation
observed during preparation discards the result. The adapter refuses directories,
checks current display metadata, reads no more than 128 KiB plus one byte to detect
oversize, closes the descriptor and stream, and returns only in-memory bytes and
display name/declared MIME, not a path or URI. A rename detected at read time refuses
the selection. Provider containment is still unavailable below API 29.

The new method does not validate the encoded media, authorize a recipient, or send.
The central DroidCommand-AI attachment validator, its individually revocable
conversation permissions, recipient-bound approval, authenticated transport, and
VictorSMS's explicit review remain necessary before any handoff. The result must
not be cached or logged. A provider or permission change that occurs entirely
between checks is not proven detected. The seven added regression tests use fake
provider data and streams; Gradle/Android/device validation is pending CI and
physical hardware respectively.

## Authenticated opaque grant discovery (2026-12-20)

With external control enabled, a configured pinned DroidCommand caller can invoke
`remote.command` with `actionRef: filemanager.scoped_media.grants.get` and exact
string args `botId` and `conversationId`. The response contains only `grantIds`:
opaque UUIDs for live browse grants matching that caller package, certificate,
bot and conversation. No matching grant returns an empty array. The existing
freshness/replay checks apply; malformed scope, unexpected args, unpinned callers
and invocation as a macro step are refused. The toggle and envelope time are
rechecked after discovery. Each match rechecks Android read access; no content
provider query, path, name, provider ID or file byte is exposed. Discovery does not
create or extend permission, and every later read must re-resolve its grant.
Legacy `filemanager.list` remains a stub. Remote folder browsing, attachment
transfer and the DroidCommand client are still open. Synthetic envelope tests
were added; Android/physical counterpart validation remains pending.

## Metadata-only envelope contract (2026-12-21)

A core-only `ScopedMediaFolderListing` adapter now implements the proposed
`filemanager.scoped_media.folder.list` direct `remote.command` operation with
exact string `botId`, `conversationId`, canonical UUID `grantId`, and optional
canonical UUID `folderHandle` (omit the handle to list the grant root).
Results are `{limited, entries:[{displayName,directory,folderHandle?}]}` with at
most 32 entries. Only directories carry a handle; file/attachment handles,
provider IDs, URIs, paths and bytes are never exported. A separate reader keeps
local preview handles out of the transport namespace. No pagination or
attachment preparation is exposed. Unavailable grants, unsupported containment
or foreign handles return a generic `not_found`. The pin, direct-command,
enable, expiry and replay gates are provided by the existing envelope executor;
grant resolution is repeated after serializing the metadata and refuses expiry
or revocation during Android permission checks.

**At the core-only #85 checkpoint, not registered in the Android bridge.** Its provider calls must be run on
a bounded background worker with cancellation/deadline handling and the local
owner's revocation lifecycle connected before wiring the service. Synthetic
envelope regressions cover the contract; CI is the first compilation/test run.

## Android metadata-only bridge wiring (2026-12-21)

The production Messenger service now registers `filemanager.scoped_media.folder.list`
alongside scoped grant discovery. Both direct operations use a process-wide single-flight
background worker; busy requests are refused rather than queued. The deadline is the
shortest of the envelope's remaining TTL, the caller timeout and ten seconds. Timeout
or service destruction suppresses late results and requests provider cancellation.
An uninterruptible provider retains the slot until it really stops; no extra workers
are spawned. The async path re-resolves the kernel-attested caller before work and after
the result, rechecks the external-control toggle and freshness, and rechecks the exact
grant(s) before returning successful metadata. Owner revocation removes the remote
reader's handles. The registered operation cannot run through the synchronous bridge
entry point. Existing non-scoped operations keep their dispatch path.

The wire still exposes only bounded metadata, not attachment handles or bytes. A grant
revoked during provider I/O is rejected on the next authorization check; synchronous
Android containment calls cannot be forcibly interrupted. Tests use synthetic providers
and worker threads. CI is the first build/test run; real paired-device validation and
DroidCommand's client folder browser remain open.
