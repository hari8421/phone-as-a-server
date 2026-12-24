# HomeOS 1.1 • Movies and music preview

Use a spare Android phone as a private media and file server for your home Wi-Fi. Pick a folder, start sharing, then pair a browser. The Pixel remains the control panel. Built for Android 13+ with a Pixel 6a in mind.

**[Start here · Installation and how-to guide](docs/HOW-TO.md)** · **[Use the built-in players](docs/PLAYERS.md)** · [Build and test](docs/DEVELOPMENT.md) · [Try a mini app](examples/Focus.html)

## Two built-in players

**Movies** offers artwork, Continue watching, My list, optional WebVTT subtitles, speed control and ten-second jumps. **Music** has device-local playlists, liked songs, a queue, shuffle, repeat and a compact bar for listening while browsing. Each paired browser controls its own stream. The app uses your own files and does not connect to a streaming subscription.

## Your first stream

1. Create an internal storage folder called `HomeOS`. Put a short MP4 and an MP3 in it.
2. Install a signed APK or [build one](docs/DEVELOPMENT.md). Open **HomeOS → Choose folder** and select that folder.
3. Tap **Start sharing** on trusted home Wi-Fi. Allow notifications for the stop button.
4. Open the displayed HTTPS address on another device on the same subnet. [Verify the phone’s certificate fingerprint](docs/HOW-TO.md#3-verify-the-phone-and-pair) before entering the one-time code.
5. Open **Library** and play a file. **Stop sharing** disconnects all browsers.

## What you can do

| Feature | How it works |
| --- | --- |
| Movies, music and photos | Play in the app or a browser. Search, filter, favorite, seek and resume video. The client decodes the original file. |
| File transfer | Download from a paired browser. Switch uploads on at the phone when needed. No remote delete or overwrite command. |
| Device controls | Set two private HTTP POST endpoints per device on the Pixel. Paired browsers can trigger configured actions. [Test with a simulated lamp](docs/HOW-TO.md#6-control-a-device). |
| Apps | Share a household note and serve self-contained HTML tools to sandboxed browser frames. Includes a focus timer. |
| Assistant | Use text, push-to-talk and optional spoken replies. Built-in actions work without a model. [Add an optional local model](docs/HOW-TO.md#8-optional-local-model) with llama.cpp in Termux. |
| Phone health | See free internal storage, battery percentage, battery temperature and paired session count. |

## Why this stack

A native Android foreground service handles HTTPS, the system folder picker and file streams. The UI uses Android System WebView on the phone and plain HTML, CSS and JavaScript in remote browsers. No Spring Boot, Node service, database daemon, cloud account, root or container is required. The APK has no third-party runtime libraries.

Each stream uses a 64 KiB copy buffer plus socket buffers. The index holds metadata. Uploads go to a temporary document in the chosen folder. There's no video transcoding, thumbnail generation or background AI process inside the APK. [Architecture and limits](docs/DEVELOPMENT.md#architecture) explain the trade-offs. No throughput or battery-life claims have been benchmarked on a physical Pixel.

## Scope and privacy

This is a personal-use preview for trusted Wi-Fi. Keep port 8443 off the public internet. All paired browsers have the same privileges. Use a dedicated folder with copies of non-sensitive files. The phone creates its own TLS identity, so web browsers will show a certificate warning. Never enter a code if you cannot verify the fingerprint.

Sharing is manually started and stops on a network change, process exit or reboot. HTML mini apps run in the paired browser. There is no arbitrary Android app execution, wake-word listener, automatic device discovery, unattended reboot recovery or built-in language model. Keep separate backups.

See the [first-run checklist and troubleshooting](docs/HOW-TO.md#9-test-before-relying-on-it) before leaving the phone unattended.
