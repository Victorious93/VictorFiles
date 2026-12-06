# Scoped media folder grants: owner picker integration checkpoint

The File-Manager app has an owner-only folder picker in Settings → Fleet, an internal Android tree adapter, and a grant registry. This checkpoint does not expose files, add any bridge operation, or change existing legacy requests.

- The adapter admits only a `content://` Storage Access Framework tree URI for which Android currently grants exact read access. It does not retain the system permission beyond Android’s picker grant lifetime; it never takes persistent permission or releases grants another feature may own.
- Register a grant only in the local owner flow after an explicit picker result, with a paired, verified caller and exact bot/conversation identifiers. Never accept a tree URI in a transport request.
- The registry returns an opaque grant ID. Each lookup matches the caller package and configured signing certificate pin, bot, conversation, requested purpose, expiration, and current Android access. Grant revocation and loss of Android access invalidate that grant only.
- Picker-created grants are memory-only and expire after 15 minutes, loss of the Android grant, revocation in Settings, or app process restart. No URI or file name is shown in Settings. The picker requires DroidCommand’s configured signing pin to match the installed build before and after selection.
- Preparing an attachment does not authorize sending it. Retain the recipient-bound review and the receiving app's send approval.

Still required: pass validated scope through the existing authenticated bridge, check descendant IDs using the provider, and repeat grant checks before reading and before handing data back. Then add bounded transfer with reviewed recipient verification, audit records without raw paths, safe recovery, and real Android tests. Until those parts land, this is an local owner flow, not working remote media browsing.

## Unwired scoped metadata reader

The internal reader checks the exact grant before and after provider I/O. It asks Android’s
[DocumentsContract descendant check](https://developer.android.com/reference/android/provider/DocumentsContract#isChildDocument(android.content.ContentResolver,%20android.net.Uri,%20android.net.Uri))
to confirm containment of the current folder and each result. Android 26–28 do not provide this
API; reads are unavailable there. On newer Android versions, a provider’s negative or failed
proof never exposes that entry. The reader uses one bounded page with file names and opaque
folder handles, not exposed provider IDs, paths, URI strings, or file bytes.

Nothing calls the reader from the bridge or from the local settings UI in this checkpoint.
Before any future delivery, derive caller and scope from verified local state, recheck the live
grant at delivery, clear known folder handles on revocation, bound and cancel provider work,
and test against real SAF providers. The reader supplies Android cancellation to metadata queries
and drops results on cancellation. The platform containment call itself is synchronous and cannot
be interrupted; integrations must run it on a worker and must not reopen a cancelled read.
Attachment preparation and outbound review remain separate.
