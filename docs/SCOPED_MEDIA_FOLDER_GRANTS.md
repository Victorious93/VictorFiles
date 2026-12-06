# Scoped media folder grants: owner picker integration checkpoint

The File-Manager app has an owner-only folder picker in Settings → Fleet, an internal Android tree adapter, and a grant registry. This checkpoint does not expose files, add any bridge operation, or change existing legacy requests.

- The adapter admits only a `content://` Storage Access Framework tree URI for which Android currently grants exact read access. It does not retain the system permission beyond Android’s picker grant lifetime; it never takes persistent permission or releases grants another feature may own.
- Register a grant only in the local owner flow after an explicit picker result, with a paired, verified caller and exact bot/conversation identifiers. Never accept a tree URI in a transport request.
- The registry returns an opaque grant ID. Each lookup matches the caller package and configured signing certificate pin, bot, conversation, requested purpose, expiration, and current Android access. Grant revocation and loss of Android access invalidate that grant only.
- Picker-created grants are memory-only and expire after 15 minutes, loss of the Android grant, revocation in Settings, or app process restart. No URI or file name is shown in Settings. The picker requires DroidCommand’s configured signing pin to match the installed build before and after selection.
- Preparing an attachment does not authorize sending it. Retain the recipient-bound review and the receiving app's send approval.

Still required: pass validated scope through the existing authenticated bridge, check descendant IDs using the provider, and repeat grant checks before reading and before handing data back. Then add bounded transfer with reviewed recipient verification, audit records without raw paths, safe recovery, and real Android tests. Until those parts land, this is an local owner flow, not working remote media browsing.
