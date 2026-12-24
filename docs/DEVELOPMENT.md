# Build, test and maintain HomeOS

[User guide](HOW-TO.md) · [Project overview](../README.md)

## Build

Use JDK 17 or 21, the Android SDK Platform 36 and Build Tools 35.0.0. The Gradle wrapper selects Gradle 8.14.3. The Android Gradle Plugin is 8.13.0. Minimum Android API is 33, target is 36. Set `ANDROID_HOME` or use Android Studio’s local SDK location. No Android NDK or Node install is needed to build.

```sh
git clone --branch fix/pixel-movie-playback https://github.com/hari8421/phone-as-a-server.git
cd phone-as-a-server
./gradlew assembleDebug lintDebug
```

On Windows, use `.\gradlew.bat assembleDebug lintDebug`. The first build downloads the Gradle distribution and build dependencies, including [ZXing Core 3.5.3](https://github.com/zxing/zxing) for local QR generation. Its [Apache 2.0 license](../app/src/main/assets/zxing-license.txt) is bundled in the APK. Install `app/build/outputs/apk/debug/app-debug.apk` on a test phone, or use Android Studio’s Run button. If USB debugging is already configured, `adb install -r app/build/outputs/apk/debug/app-debug.apk` updates a compatible debug install.

The standard build includes the ABIs shipped in the LibVLC Android archive. For a smaller release targeting an ARM64 phone like the Pixel 6a, use `./gradlew -PhomeosAbi=arm64-v8a assembleRelease lintRelease`. Omit the property for a multi-ABI build. The app uses prebuilt native libraries, and Gradle resolves AndroidX and the AAR through the configured repositories.

## Signing and upgrades

For a long-lived installation, create your own signing key using **Build → Generate Signed Bundle / APK → APK** in Android Studio. Back up the keystore and password securely outside the repo. Increment `versionCode` in [app/build.gradle](../app/build.gradle) for each update. Alternatively run `./gradlew assembleRelease lintRelease` and use Android SDK `apksigner` on `app/build/outputs/apk/release/app-release-unsigned.apk`.

```sh
apksigner sign --ks /private/path/homeos.jks --out HomeOS.apk app/build/outputs/apk/release/app-release-unsigned.apk
apksigner verify --verbose --print-certs HomeOS.apk
```

The personal preview uses a separate signing certificate with SHA-256 `6e717c99dd7e1ec7a6a4c0a7df158eb7008e2e213d5cf8e208a74777b4d73403`. A personal or debug key cannot update that preview in place. Use your own build from the start if you plan to maintain this installation. Before switching keys, save the shared note and device settings privately, verify your file backups, uninstall the previous app, reinstall, select the folder and pair again. The server’s TLS certificate is generated independently by each installation.

## Automated checks

The JVM harness uses a disposable loopback TLS listener with the production HTTP parser and pairing, streaming and routing code. A temporary filesystem backend stands in for Android content providers. It never contacts your home devices. Use Bash, a JDK, Python 3 and the desktop implementation of org.json.

```sh
mkdir -p build/test-tools
curl -fL https://repo.maven.apache.org/maven2/org/json/json/20250517/json-20250517.jar -o build/test-tools/json.jar
export JSON_JAR="$PWD/build/test-tools/json.jar"
bash tests/check.sh
```

To exercise real file formats, install FFmpeg with libx264, libx265 and libvpx-vp9. Run `TEST_CLIPS=1 bash tests/check.sh`. It creates silent test patterns, uploads them over loopback HTTPS, retrieves disjoint ranges, compares the reassembled bytes and decodes them with desktop FFmpeg. This tests the server transport independently of the Android decoder.

For dashboard unit tests, install Node 20+ and the test-only DOM library in a build directory.

```sh
npm install --prefix build/test-tools --no-save --package-lock=false jsdom@26.1.0
NODE_PATH="$PWD/build/test-tools/node_modules" node tests/dashboard.cjs
```

The DOM tests simulate the Android bridge and browser RPC replies. They do not render pixels, run real speech services or decode video. Before shipping a change, perform the [physical-device checklist](HOW-TO.md#9-test-before-relying-on-it). Also try rotation, screen lock, app switch, network loss, notification stop, large-file transfer and any new WebView version.

## Architecture

| Component | Responsibility |
| --- | --- |
| [Main](../app/src/main/java/dev/homeos/Main.java) | Local dashboard, system folder picker, speech input and text-to-speech. The WebView only serves bundled UI assets and selected media. No remote page can request the phone bridge through a public API route. |
| [Sharing](../app/src/main/java/dev/homeos/Sharing.java) and [Lan](../app/src/main/java/dev/homeos/Lan.java) | Single-address foreground listener, active-network checks, VPN-only recovery and disconnect cleanup. [Route](../app/src/main/java/dev/homeos/Route.java) separates private Wi-Fi, Tailscale-range VPN and single-peer private VPN policies. |
| [Identity](../app/src/main/java/dev/homeos/Identity.java) | Android Keystore EC key and self-signed certificate, fingerprint and TLS context. |
| [Portal](../app/src/main/java/dev/homeos/Portal.java) and [Pairing](../app/src/main/java/dev/homeos/Pairing.java) | Bounded TLS 1.2/1.3 HTTP/1.1 server. One request per socket, at most 12 workers, explicit routes, no chunked request bodies. In-memory, one-use pairing codes and expiring Secure, HttpOnly, SameSite=Strict cookies. |
| [Folder](../app/src/main/java/dev/homeos/Folder.java) and [Library](../app/src/main/java/dev/homeos/Library.java) | Document-tree permission, bounded metadata scans, immutable catalog snapshots, per-request seekable streams, HTTP single-range handling and upload cleanup. |
| [Home](../app/src/main/java/dev/homeos/Home.java) and [Actions](../app/src/main/java/dev/homeos/Actions.java) | Shared note revisions, status, allowlisted device actions and loopback-only model requests. |
| [Backup](../app/src/main/java/dev/homeos/Backup.java), [BackupJob](../app/src/main/java/dev/homeos/BackupJob.java) and [BackupTransport](../app/src/main/java/dev/homeos/BackupTransport.java) | Read-only sender tree, scheduled unmetered photo copies, explicit certificate verification and a separate upload-only grant. |
| [Server tab](../app/src/main/assets/server.js) and [Health](../app/src/main/java/dev/homeos/Health.java) | Owner-only administration, folder actions, profiles, session revocation, QR sharing and in-memory metrics. |
| [MovieActivity](../app/src/main/java/dev/homeos/MovieActivity.java) and [Playback](../app/src/main/java/dev/homeos/Playback.java) | Private native movie player, track selection, decoding fallback, caption matching, seeking and resume rules. |
| [Artwork](../app/src/main/java/dev/homeos/Artwork.java) and [gallery.js](../app/src/main/assets/gallery.js) | On-demand image previews, video frames, album art and full-screen navigation. |
| [Dashboard](../app/src/main/assets/main.js) | Same interface on phone and browser. Native bridge for local actions and HTTPS calls for remote actions. |

The server is deliberately small and suitable for a few trusted clients. It accepts a subset of HTTP, uses a 12-second socket read timeout, streams files directly and does no transcoding. One upload and one model request can run at a time. The UI polls when visible. Library metadata is refreshed after uploads, phone startup or an explicit scan. Read-only folder access works for playback when the provider supports seeking. Uploads need create and rename support.

### Permissions and trust boundaries

- `INTERNET` and `ACCESS_NETWORK_STATE` provide sockets and active network state. `RECEIVE_BOOT_COMPLETED` supports persisted backup jobs and optional [VPN recovery](../app/src/main/java/dev/homeos/Recover.java). `CHANGE_NETWORK_STATE` satisfies the Android [connected-device foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device) prerequisite. HomeOS does not change system Wi-Fi settings. `POST_NOTIFICATIONS` exposes the foreground notification with its stop control.
- No broad storage, contacts, microphone or location permission. Speech recognition uses a system activity. The app requests offline preference, which the provider can ignore. Mini apps only run in remote browser frames. Never add a WebView navigation path to user-supplied HTML.
- The browser dashboard uses HTTPS. Cleartext is enabled for user-defined, same-subnet device POSTs and the local model endpoint. The handset stores model credentials, note and device URLs in app-private preferences. They are excluded from backups. Do not put high-value credentials into these fields.
- Expect a fresh installation to have a new self-signed certificate. Check the fingerprint before pairing. Remote access uses a separately configured Android VPN. No wildcard listener, public hosting, UPnP mapping or built-in VPN endpoint is provided.
- When raising target SDK to 37+, implement and test the [Android local-network permission](https://developer.android.com/privacy-and-security/local-network-permission) before enabling discovery, device controls or listener startup.

### Access model

- Profile checks apply both to catalog responses and direct file, mini app and download URLs. A separate cached shared catalog excludes personal and backup folders. A personal catalog strips its private prefix. Authorization stays on the server.
- The server persists profiles and digests of trusted tokens in app-private preferences. The sender stores its own bearer token and the certificate fingerprint in private preferences. Ordinary browser sessions, codes and QR keys are memory-only. Stop sharing clears all access. The owner must explicitly issue new codes.
- The first backup connection collects the certificate fingerprint and fails the TLS handshake deliberately. Only after manual verification does a new connection check the certificate validity dates and exact SHA-256 match before sending credentials. A new server identity requires re-pairing.
- Only the selected Android VPN address is bound in VPN mode. The IP range does not authenticate the provider. See [VPN setup and limitations](REMOTE-AND-BACKUP.md). When recovery is armed, a changed VPN address still requires manual intervention.
- The photo sender checks source metadata, streams files sequentially and records completions. The receiver compares bytes on same-name backup retries and batches catalog refreshes. There is no cloud replication or synchronization of deletes.

## Player implementation

The local dashboard uses [players.js](../app/src/main/assets/players.js) to send an indexed movie ID, a resume time in milliseconds and a flag for the next episode. Main validates the catalog entry and resolves the document URI. The unexported MovieActivity runs in `:cinema` and reads a file descriptor from Android storage. It does not need a network listener or a copy of the movie. It accepts a matching WebVTT or SRT file of up to 2 MiB and deletes the temporary caption copy when the session ends.

LibVLC starts in automatic mode. A decoder error, a 20-second playback startup timeout after the play call or ten seconds of playback without a video output triggers one retry in software. An explicit user action can grant a chosen external viewer temporary read access to that movie. The player returns the position, duration and requested action to Main. The dashboard stores seconds for compatibility with older bookmarks. A failed open should leave an existing bookmark intact.

The browser player and the optional web fallback use HTML video, WebVTT and byte ranges. Music reuses an audio element outside the modal. Playlists, liked songs and resume positions are local to the active client profile. Signing out stops playback. A client’s queue lives only for the current dashboard session.

The server checks each profile before serving `/art/{id}` or `/photo/{id}`. The Android preview generator limits work to two concurrent decodes, keeps up to 10 MiB of compressed previews in memory and pauses new work at severe thermal status. The photo grid uses reduced images. The viewer requests the original and falls back to a scaled JPEG when needed.

### LibVLC source and license

HomeOS uses VideoLAN’s unmodified [LibVLC Android 3.7.8 archive](https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.8/) under the [GNU Lesser General Public License 2.1](../app/src/main/assets/libvlc-license.txt). The license is included in the APK. The archive’s SHA-256 is `ee3392ee90b8dc36bee683191aed1c77a250e8329b8688630d05f8f9486ed726`.

- [Java sources](https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.8/libvlc-all-3.7.8-sources.jar)
- [Android bindings and build scripts at revision 0c32e70](https://code.videolan.org/videolan/libvlcjni/-/tree/0c32e70)
- [VLC source at revision 9a9dea46d6](https://code.videolan.org/videolan/vlc/-/tree/9a9dea46d6)

To link your own compatible build, follow VideoLAN’s Android build instructions at the binding revision, place your replacement AAR in `app/libs/` and change the LibVLC dependency in [app/build.gradle](../app/build.gradle) to `implementation files('libs/libvlc-all.aar')`. Keep the AndroidX dependencies and JNI keep rules, rebuild and sign with your own key. Use a separate test installation when the key differs.

## Preview verification

The 1.3.1 ARM64 release passed assembly, signing, alignment, manifest, native library, asset and ZIP checks. Release lint reported zero errors and ten warnings. These cover dependency updates, the ARM64-only preview, the WebView bridge, backup trust handling, storage checks, a layout optimization and gesture accessibility. The gesture detector forwards confirmed taps to `performClick()`.

The loopback harness tests actual TLS requests, pairing, origin checks, expiry, rate limits, trusted sessions, cross-profile preview denials, QR links, uploads, protected captions and concurrent media ranges. It exercises a pinned photo transfer, wrong fingerprint rejection and revoked sender rejection. Network eligibility is tested with synthetic addresses. The optional format tests passed for H.264 MP4, HEVC MKV and VP9 WebM.

The dashboard tests simulate the Android bridge and paired browser requests. They cover movie launch and resume, browser recovery, gallery navigation, zoom and full view, music queue and playlists, file controls, profile changes, backup verification, voice commands and logout. Chromium layout checks used phone and desktop viewports and mocked media and Android controls.

A physical Pixel and a second device are still needed for end-to-end testing of native video and audio, subtitle rendering, Android storage, backup jobs, interruption handling, VPN routing, device controls and the optional Termux model. Run the [device checklist](HOW-TO.md#9-test-before-relying-on-it) and [mobile-data check](REMOTE-AND-BACKUP.md#recommended-setup-with-tailscale).
