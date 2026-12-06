# Scoped media folder grants: owner picker integration checkpoint

The File-Manager app has an internal Android tree adapter and a grant registry. This checkpoint does not expose files, add any bridge operation, or change existing legacy requests.

- The adapter admits only a `content://` Storage Access Framework tree URI for which Android currently records exact persisted read access. It never acquires or releases OS permissions itself.
- Register a grant only in the local owner flow after an explicit picker result, with a paired, verified caller and exact bot/conversation identifiers. Never accept a tree URI in a transport request.
- The registry returns an opaque grant ID. Each lookup matches the caller package and configured signing certificate pin, bot, conversation, requested purpose, expiration, and current Android access. Grant revocation and loss of Android access invalidate that grant only.
- Grants are memory-only and expire after no more than 24 hours; an app process restart requires a new local grant. Android’s persistent URI permission is separate and may be shared with another feature.
- Preparing an attachment does not authorize sending it. Retain the recipient-bound review and the receiving app's send approval.

Still required: wire the owner picker and revocation UI, pass validated scope through the existing authenticated bridge, check descendant IDs using the provider, and repeat grant checks before reading and before handing data back. Then add bounded transfer with reviewed recipient verification, audit records without raw paths, safe recovery, and real Android tests. Until those parts land, this is an authorization building block, not working remote media browsing.
