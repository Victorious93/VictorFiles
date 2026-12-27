# Send files between VictorFiles and a VictorLinux PC

VictorFiles reaches a VictorLinux PC through **My PC**: a key-only SFTP session pinned to the PC's
host key. From the phone you can browse the PC in a pane, copy or move both ways, and **Send to PC**
from the selection bar. The general guide is [docs/MYPC.md](MYPC.md). The design behind the
VictorLinux extras is [docs/design/VICTORLINUX_INTEGRATION.md](design/VICTORLINUX_INTEGRATION.md).

VictorFiles and VictorLinux stay standalone. Neither needs the other.

Checked against VictorLinux `main` at `b6c10aa` (27 Dec 2026). Not yet tested on a real VictorLinux
PC with a real phone.

## How files travel

- Files go over **SFTP** on VictorLinux's own OpenSSH server. That is the only VictorLinux service
  that accepts files. The inference gateway has no file routes, and the Victorious Mesh file share
  on port 8090 is read-only (uploads get HTTP 405).
- SSH on VictorLinux is off by default, key-only, user **`victor`**, and listens only on the
  address you choose (LAN or mesh/Tailscale IP).
- The phone logs in with its own Android Keystore key. No password is stored anywhere.

## 1. Add the PC in VictorFiles

1. Tools → **My PC** → **+** → pick **VictorLinux**. This fills user `victor` and port 22.
2. **Hosts:** the address SSH will listen on, LAN first, for example `192.168.1.20, pc.tail1234.ts.net`.
3. **Send folder** (optional): leave empty to use VictorLinux's documents folder (see below), or type
   one such as `~/Inbox`. It must already exist on the PC.
4. Tap **Save**. The app shows this phone's key line:

   ```
   restrict ecdsa-sha2-nistp256 AAAAE2VjZHNh… victorpc:<deviceId>:filemanager
   ```

   Tap **Copy line**. VictorLinux accepts the whole line, `restrict` included.

## 2. Turn SSH on (VictorLinux)

- **Arch edition:** Control Center → **Server & Access** → SSH. Paste the line, **Add key**, set the
  listen address to the LAN or Tailscale IP (not `127.0.0.1`), then **Enable**.
- **Debian / Pi edition:** the Tk Control Center **SSH** tab, or `victor-ctl ssh enable`. The older
  `victor-priv ssh-enable KEYFILE BIND` also works, with the key line in a file owned by `victor`.
- **Over Victorious Mesh:** turn on **SSH over the mesh** in the Mesh tab; it listens on the mesh
  address only.

Show the host key on the PC:

```sh
ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub
```

## 3. Pin the host key

In VictorFiles tap **Open in pane**. Compare the key shown with the one on the PC and tap
**It matches, pin it** only if they match. Nothing is sent before that.

## 4. Send, browse and pull

- **Send:** select files or folders on the phone, tap the cloud-upload button in the selection bar,
  pick the VictorLinux PC, check the folder, count and size, and tap **Send**.
- **Browse and pull:** **Open in pane**, then copy from the PC pane to a phone folder in the other pane.
- Every transfer writes `<name>.partial`, resumes after a drop, checks size and SHA-256, and only
  then takes the real name. A taken name gets `(1)`.
- Encrypted backups (VictorAuth, VictorVault) are sent byte for byte and stay encrypted.

With no send folder set, VictorFiles uses the first of these that exists on the PC:
`/run/victor/data/documents`, `/run/victor/root/documents`, `~/VictorData/documents`,
`/mnt/victordata/victorlinux/documents`, `/mnt/victordata/tori/documents`,
`~/victor-data/documents`, `~/victor-storage/documents`, `~/documents`, `~/Documents`.
If none exists, it uses home.

## After a reboot

- Your `authorized_keys` lines are saved on persistent storage (Arch
  `victorlinux/security/ssh_authorized_keys`, Debian/Pi `secrets/ssh_authorized_keys` on
  `VICTORDATA`) and come back after a reboot. In a temporary session they are not saved.
- SSH itself stays off until you enable it again.
- On the live Arch and Debian editions the **SSH host key is new after every boot** (the image
  ships no host keys and does not save them). VictorFiles then blocks the connection and shows
  **This PC's identity changed, which is expected after a VictorLinux reboot**, with the old and
  new keys. Turn SSH on again on the PC, run `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub`
  there, and tap **It matches, pin the new key** only if it matches. Nothing is re-pinned on its own.

## If something goes wrong

| What you see | What to try |
| --- | --- |
| Can't reach the PC | SSH is off after a reboot. Check the listen address is the LAN or Tailscale IP, not `127.0.0.1`. |
| The key was refused | Add the line from **Key** for the user `victor`. In a temporary session the keys were not saved. |
| This PC's identity changed | Expected after a reboot of the live editions. Compare on the PC and pin the new key only if it matches and you rebooted it yourself. |
| Send folder not found | Create the folder on the PC, or clear the send folder (Tools → My PC → **Change**). |

## Not built yet

- Quick links to Models, Documents and Backups.
- Send `.gguf` files to the models folder.
