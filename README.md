# HomeOS 1.3 · Private Android home server

Use a spare Pixel 6a or another Android 13+ phone to serve your media and files. The Pixel is the owner console. Other devices use an HTTPS browser. Wi-Fi is the default. For access away from home, choose Tailscale or an existing private IPv4 VPN.

**[Install and set up HomeOS](docs/HOW-TO.md)** · **[Private access and photo backups](docs/REMOTE-AND-BACKUP.md)** · [Movie and music players](docs/PLAYERS.md) · [Build and test](docs/DEVELOPMENT.md)

## Your first stream

1. Create **Internal storage → HomeOS** on the Pixel. Copy a short MP4 and an MP3 into it.
2. Install the signed preview or [build the APK](docs/DEVELOPMENT.md). Open **HomeOS → Choose folder** and grant access to that folder.
3. On trusted home Wi-Fi with the server VPN disconnected, tap **Start sharing**. Allow notifications for the stop control.
4. On a second device on the same subnet, open the exact HTTPS address shown on the Pixel. [Verify the certificate fingerprint](docs/HOW-TO.md#3-verify-the-phone-and-pair) and enter the one-use guest code.
5. Choose **Library → Movies** or **Music**. Each device plays its own stream.

## What’s in this preview

| I want to… | Where to start |
| --- | --- |
| Watch or listen away from home | [Server → Network](docs/REMOTE-AND-BACKUP.md#1-choose-how-the-pixel-is-reachable). Connect a VPN app on both devices. Keep port 8443 off the public internet. |
| Give someone access | [Server → People](docs/REMOTE-AND-BACKUP.md#2-create-a-profile). Choose a Viewer, Contributor, Household, Personal folder or Backup only profile. Revoke individual sessions here. |
| Copy my camera photos | [Server → Photo backup](docs/REMOTE-AND-BACKUP.md#3-back-up-photos-from-another-android-phone) in HomeOS on a second Android phone. Choose a camera folder, verify the server and schedule copies. |
| Organize or share one file | [Library → All files](docs/REMOTE-AND-BACKUP.md#4-manage-files-and-share-a-qr-code). Rename, move, create folders, restore trash or issue a ten-minute QR download link. |
| Check the phone | [Server → Health](docs/REMOTE-AND-BACKUP.md#5-monitor-the-pixel). See uptime, app CPU and traffic, available RAM, heat, storage warnings and recent activity. |
| Play films and songs | [Library](docs/PLAYERS.md). Use artwork, captions, Continue watching, favorites, local playlists, shuffle and a queue. |
| Control devices | [Devices](docs/HOW-TO.md#6-control-a-device) in Wi-Fi mode. Set two private HTTP POST endpoints per device. |
| Run a small app | [Apps](docs/HOW-TO.md#5-run-mini-apps). Edit a household note or launch trusted, self-contained HTML in a sandboxed browser frame. Try the [focus timer](examples/Focus.html). |
| Ask the assistant | [Assistant](docs/HOW-TO.md#7-use-the-assistant). Use text, push-to-talk and optional spoken replies. [Connect a local model](docs/HOW-TO.md#8-optional-local-model) using llama.cpp in Termux. |

## Design and limits

A native Android foreground service handles HTTPS and streams original files with 64 KiB copy buffers. The Android document picker scopes file access. The dashboard uses Android System WebView and ordinary browser APIs. The app uses ZXing Core for QR encoding. Wi-Fi sharing runs without root, a cloud account, Spring Boot or a separate application server.

Use a dedicated local folder and keep an independent backup. A self-signed HTTPS identity belongs to each Pixel installation. Verify its fingerprint before pairing. The default guest can download shared files. Personal and backup folders are protected by HomeOS permissions and remain accessible to the Pixel owner. Manual **Stop sharing** revokes every session, including backup phones. VPN recovery after an interruption is opt-in.

This is a personal-use preview. There is no transcoder, always-listening microphone, Android app runner or public hosting mode. Test [screen-off operation and network changes](docs/HOW-TO.md#9-test-before-relying-on-it) on your own hardware. [Verification details](docs/DEVELOPMENT.md#preview-verification) distinguish automated checks from device tests.
