# Private remote access, people and photo backup

[Install and play your first file](HOW-TO.md) · [Players](PLAYERS.md) · [Build and test](DEVELOPMENT.md)

Use the Pixel as the server. You control its settings in the **Server** tab of the Android app. A web browser can stream or download permitted files. Install HomeOS on a second Android phone only if you want that phone to send photo backups.

Start with a few test files. Pair the devices while they are together so you can verify the HTTPS certificate and read the one-time code on the Pixel.

## 1. Choose how the Pixel is reachable

| Choose in Server → Network | Who can reach the pairing page | When to use it |
| --- | --- | --- |
| **Wi-Fi only** · default | Devices on the same private IPv4 Wi-Fi subnet | Watching at home without a VPN app |
| **Tailscale VPN** | Allowed VPN clients with addresses in `100.64.0.0/10` | A phone, laptop or tablet away from home |
| **Private VPN** | One configured private IPv4 client on your VPN | An existing WireGuard tunnel or similar network |

HomeOS uses one listener at a time on the selected address, TCP port 8443. A VPN app supplies the tunnel, routes, peer identities and keys. HomeOS provides HTTPS, pairing and file permissions inside that network. It does not host a VPN endpoint, route traffic for other apps or sign you into a VPN. It checks the active Android VPN transport and IP range. It cannot establish which provider owns that network. Use only a VPN you control.

**Keep port 8443 private.** Do not set up router port forwarding, a public tunnel, Tailscale Funnel or a public proxy. You do not need a public IP address for the Tailscale setup. A typical consumer VPN used for browsing may prevent devices from connecting to one another.

### Recommended setup with Tailscale

1. On the Pixel, finish active transfers and tap **Stop sharing**. This revokes all current sessions. Keep a dedicated folder selected in HomeOS.
2. [Install Tailscale on Android](https://tailscale.com/docs/install/android) and on your [other device](https://tailscale.com/download). Join both to the same private Tailscale network, called a tailnet. Approve the VPN connection and check that both devices are connected. Do not exclude HomeOS from the VPN.
3. On the Pixel, allow [incoming connections](https://tailscale.com/docs/features/client/manage-preferences). Check the [tailnet access policy](https://tailscale.com/docs/features/access-control/acls). Limit access to this Pixel on TCP 8443 to your intended devices or users. Review any broad allow rules that already exist.
4. On the Pixel open **HomeOS → Server → Network → Change network → Tailscale VPN**. Optionally check **Reconnect automatically**, then tap **Save network**. You can reopen the VPN app or Android VPN settings from this screen.
5. Tap **Start sharing**. Confirm the displayed address matches the Pixel’s Tailscale IPv4 address. For example, if the Pixel shows `100.80.12.34`, open `https://100.80.12.34:8443` on the connected client. Use the numeric address shown by HomeOS. The server checks the HTTP Host header, so an alias or MagicDNS hostname will fail.
6. [Verify the certificate](HOW-TO.md#3-verify-the-phone-and-pair). For a short read-only session, enter the guest code from **Home**. For regular access, follow [Create a profile](#2-create-a-profile) first. A named Viewer with **Trust for 30 days** works well for a personal streaming device.
7. **Test before leaving home.** Keep the Pixel connected at home. Turn off Wi-Fi on the client, leave its VPN connected over mobile data and reload the library. Try seeking in a short video. Disconnect the client VPN and make a fresh request. It should fail. Reconnect the VPN to restore access. A buffered player can continue briefly. Streaming can use significant mobile data.

### Existing WireGuard or private VPN

First establish a working tunnel between your devices using your own VPN configuration. See [WireGuard’s quick start](https://www.wireguard.com/quickstart/). The tunnel must route traffic both ways and preserve the client’s source address. HomeOS needs an Android VPN connection visible to the app with a private address in `10.0.0.0/8`, `172.16.0.0/12` or `192.168.0.0/16`. Choose an address range distinct from your home Wi-Fi. IPv6-only tunnels are unsupported.

For example, suppose the Pixel has VPN address `10.7.0.1` and the laptop has `10.7.0.2`.

1. Stop sharing, connect the VPN on both devices, then choose **Server → Network → Change network → Private VPN** on the Pixel.
2. Enter **`10.7.0.2`** as the allowed client. Tap **Save network → Start sharing**.
3. On the laptop, open **`https://10.7.0.1:8443`**. Check the fingerprint and pair. Another VPN peer should be unable to connect. Changing the allowed peer requires stopping sharing.

### What happens on a disconnect

- HomeOS closes the listener when it detects a network or address change. New connections must still match the selected route. It never falls back to a public or Wi-Fi listener from VPN mode.
- Automatic reconnect is optional and available only in the VPN modes. A successful manual start records the approved VPN address. HomeOS can retry after a disconnect, severe heat or a restart, including after the Pixel is unlocked following a reboot. The VPN itself must come back with the same address. Android may delay or block restart. A force-stop requires opening the app again.
- Only unexpired trusted sessions can return after recovery. Temporary sessions, file links, active codes and browser upload permission are cleared. No pairing code is issued on recovery. Tap **Guest code** or use **People** when needed.
- **Stop sharing** on the Pixel or its notification disarms recovery, disconnects clients and revokes all sessions, including backup phones. To stop one client without disturbing the rest, use **Server → People → Revoke**.
- Wi-Fi device webhooks are unavailable in VPN mode. The media players, approved files, photo backup, shared note and optional local AI remain available according to profile permissions.

## 2. Create a profile

Open **Server → People → Add profile**, give the device or person a unique name and choose permissions. You can create up to 20 named profiles. The owner on the Pixel can see every folder, including backups.

| Profile | Files visible in a browser | Uploads | Additional access |
| --- | --- | --- | --- |
| Guest or Viewer | Shared library | No | Read, stream and download |
| Contributor | Shared library | When the owner enables them | As above |
| Household | Shared library | When enabled | Note, full rescan, configured local AI and Wi-Fi device controls |
| Personal folder | Only its own folder | When enabled | Separate space for each profile |
| Backup only | None | Still photos from a paired HomeOS sender | Separate destination, no browsing |

1. Start sharing and choose **People → Pair** beside the profile. Select **Trust for 30 days** only on your own device. Guest access and ordinary browser sessions last up to 12 hours. Backup access lasts up to 30 days. Sessions expire even if you keep using them.
2. Tap **Generate code**. The Pixel returns to **Home**. Verify the name and give the intended device the eight-digit code. It expires in five minutes, works once and replaces any unused code. A backup code only works in the sender app.
3. For browser uploads, enable **Home → Browser access → Allow browser uploads**. A Personal folder is created on its first upload. The owner can see its `HomeOS-user-…` name and indexed byte count under People. Other shared and personal profiles cannot access that directory through HomeOS.
4. To check access, compare the short session label on the client’s **Home** page with the entry under **People → Sessions**. Up to 24 sessions may coexist. Revoking a session invalidates new requests and closes its active transfers. Removing a profile revokes all its sessions. Its files stay on the Pixel. Reusing the same display name creates a separate profile.

Personal folders are separated by server permissions. They are ordinary Android files, visible to the Pixel owner and any app with appropriate filesystem access. Moving a file out of its private directory can make it shared. Never select a private folder, backup source or their parent as a new shared root. Use different OS or browser profiles for different people. Cookies are shared across tabs at one address. Local history and downloads can outlive sign-out.

## 3. Back up photos from another Android phone

**On the server Pixel**

1. Choose a local, writable shared folder with ample space. Select the intended network, start sharing and create a separate **Backup only** profile for each phone.
2. Choose **People → Pair → Generate code**. On **Home**, open **Verify certificate before pairing** and keep the address, fingerprint and code visible. You can leave browser uploads off.

**On the phone with your photos**

1. Install the same HomeOS APK. Connect to the server’s private network. Leave sharing off on this phone.
2. Open **Server → Photo backup → Choose folder**. Select the camera folder itself, such as **DCIM → Camera**, and grant read access. Only files directly inside the selected folder are copied.
3. Tap **Connect**, enter the server address and choose **Check certificate**. Compare the full SHA-256 fingerprint with the one on the Pixel. If it differs, cancel. If it matches, check the confirmation, enter the Backup only code and tap **Pair for backup**.
4. Try **Back up now** on a small test folder. Check the result on the sender and inspect the private folder on the Pixel. Allow a few seconds for indexing. Compare a copy with the original. Repeat the run to check that unchanged photos are skipped.
5. Tap **Turn on** under Schedule. HomeOS asks Android to run about every six hours on an unmetered network when the battery is adequate. Android can defer jobs, especially with battery restrictions. **Back up now** can use mobile data over a VPN. Keep the app open for large manual transfers.
6. Pair again after expiry, a manual server stop or a certificate or address change. Check the fingerprint again and turn scheduling back on. **Forget setup** clears the sender’s saved access and copy history. Revoke its old session on the Pixel as well.

**Limits and recovery**

- Supported extensions are JPG, JPEG, PNG, WebP, HEIC, HEIF, AVIF and DNG. Each file must have a known, positive size up to 512 MiB. Videos and subfolders are skipped. A browser may need to download some formats to view them.
- This is a one-way copy. Neither device mirrors deletions. A copy marker uses the source document identifier, size, modification time, certificate and destination profile. Changes that preserve all of those values may be missed. Deleting a server copy does not automatically cause another upload.
- Files get a `Photo-…` prefix. A retry of the same name succeeds only if the bytes match. A conflicting file stays untouched. If the server is full, free space first. Check Android Files if the library reaches the 3,000-file index limit.
- Keep a separate verified backup before deleting originals. The phone, its storage and a VPN connection can all fail.

## 4. Manage files and share a QR code

- On the Pixel open **Library → All files**. Use the folder selector to narrow the list. Choose **•••** beside a file to rename it, move it to an indexed folder, send it to trash or share a link. **Folders & trash → New folder** creates a subfolder. Changes depend on the Android storage provider supporting these actions.
- **Trash** renames a file with the `HomeOS-trash-` prefix and hides it from HomeOS. It still occupies space. Use **Folders & trash → Restore** to undo this. Use Android Files for permanent deletion only after verifying a backup. File management clears current QR file links.
- **Address QR** opens the server and still requires pairing. **Share by QR** creates a separate, unpaired download link to that file for ten minutes. Anyone with the link and network access can use it, even for a personal file. Verify the server address and certificate first. Do not paste a link into a public chat. Up to 20 file links can be active. Choose **People → Revoke all links** to end them early. Revocation cannot recall a downloaded copy.

## 5. Monitor the Pixel

**Server → Health** shows sharing uptime, active requests, an estimate of HomeOS CPU use across all cores, available and total RAM and Android’s app traffic counters. Battery temperature and Android thermal status are different measurements. The chart keeps up to 60 in-memory readings, at most one per minute. Recent activity lists up to 15 events in memory. Dark mode follows the system theme.

Allow notifications for the stop button and warnings during sharing. Below 1 GiB of internal space, HomeOS warns you. Uploads must leave at least 512 MiB. At severe Android thermal status, sharing stops and new model requests and photo transfers are blocked. Let the phone cool before restarting. Monitor the separate Termux model yourself.

## If remote access fails

| Symptom | Next check |
| --- | --- |
| No VPN address | Check that the VPN is connected on Android, visible to HomeOS and using the correct IPv4 range. Compare the address in the VPN app with the address on HomeOS. |
| The address times out | Check both clients are connected, the Pixel permits incoming traffic and the policy allows TCP 8443. For Private VPN, check the allowed peer and both tunnel routes. |
| The browser rejects the address | Use the exact numeric HTTPS address displayed. If you cannot verify its certificate, stop and use a browser that lets you inspect it. |
| It worked before reboot | Unlock the Pixel, reconnect its VPN and check HomeOS. If the VPN address changed, stop, start manually and pair again. |
| Backups stall | Check the session expiry, folder grants, free space and sender status. Try a small manual transfer on unmetered Wi-Fi. A browser code cannot authorize backups. |
| A setup step is missing | Confirm you opened the installed Android app on the correct device. Owner settings never appear in a paired browser. |
