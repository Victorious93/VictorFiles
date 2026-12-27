# Send files between VictorFiles and VictorCloud

[VictorCloud](https://github.com/Victorious93/VictorCloud) is a planned private home cloud: a drive
on a Raspberry Pi, or on an old Android phone running Termux. As of 27 Dec 2026 it is a design only
(no server scripts yet). Its design serves files over **SFTP** (OpenSSH on the Pi, port 22; Termux
`sshd` on the phone, port 8022), plus SMB and Syncthing.

VictorFiles uses the SFTP side through **My PC** ([docs/MYPC.md](MYPC.md)). Nothing extra is needed
on the VictorCloud side. Not yet tested against a real VictorCloud server.

## Set it up

1. On the server, make sure SSH is running and reachable only on your home network or your own
   VPN (VictorCloud's rule: never open it to the internet).
2. In VictorFiles: Tools → **My PC** → **+** → pick **VictorCloud**.
   - **User:** your login on the Pi. On Termux any user name works; `whoami` shows the usual one.
   - **Port:** 22 on a Pi, **8022** on a Termux phone.
   - **Send folder:** the folder on the drive, for example `/mnt/victorcloud/inbox` on the Pi or
     `~/storage/external-1/inbox` on Termux. It must already exist.
3. Tap **Key**, **Copy line**, and add it to `~/.ssh/authorized_keys` on the server
   (on Termux: `~/.ssh/authorized_keys` inside Termux's home).
4. **Open in pane** and pin the host key after comparing it:
   - Pi: `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub`
   - Termux: `ssh-keygen -lf $PREFIX/etc/ssh/ssh_host_ed25519_key.pub`

## Use it

- **Send:** select phone files or folders → cloud-upload button → pick the VictorCloud server →
  **Send**. Resumable, size and SHA-256 checked, `name (1)` on a clash.
- **Pull:** **Open in pane** and copy from the server pane to a phone folder.
- Encrypted VictorAuth and VictorVault backups are copied as they are and stay encrypted.

SMB shares from VictorCloud can also be added in the Network screen, but SMB needs a password; the
SFTP route above needs none.
