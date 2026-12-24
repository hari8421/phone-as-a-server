# Build, test and maintain HomeOS

[User guide](HOW-TO.md) · [Project overview](../README.md)

## Build

Use JDK 17 or 21, the Android SDK Platform 36 and Build Tools 35.0.0. The Gradle wrapper selects Gradle 8.14.3. The Android Gradle Plugin is 8.13.0. Minimum Android API is 33, target is 36. Set `ANDROID_HOME` or use Android Studio’s local SDK location. No Android NDK or Node install is needed to build.

```sh
git clone --branch preview/media-players https://github.com/hari8421/phone-as-a-server.git
cd phone-as-a-server
./gradlew assembleDebug lintDebug
```

On Windows, use `.\gradlew.bat assembleDebug lintDebug`. The first build downloads the Gradle distribution and build dependencies. Install `app/build/outputs/apk/debug/app-debug.apk` on a test phone, or use Android Studio’s Run button. If USB debugging is already configured, `adb install -r app/build/outputs/apk/debug/app-debug.apk` updates a compatible debug install.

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
| [Sharing](../app/src/main/java/dev/homeos/Sharing.java) and [Lan](../app/src/main/java/dev/homeos/Lan.java) | User-started foreground service, pinned private Wi-Fi interface, same-prefix peer filtering and network-loss shutdown. |
| [Identity](../app/src/main/java/dev/homeos/Identity.java) | Android Keystore EC key and self-signed certificate, fingerprint and TLS context. |
| [Portal](../app/src/main/java/dev/homeos/Portal.java) and [Pairing](../app/src/main/java/dev/homeos/Pairing.java) | Bounded TLS 1.2/1.3 HTTP/1.1 server. One request per socket, at most 12 workers, explicit routes, no chunked request bodies. In-memory, one-use pairing codes and expiring Secure, HttpOnly, SameSite=Strict cookies. |
| [Folder](../app/src/main/java/dev/homeos/Folder.java) and [Library](../app/src/main/java/dev/homeos/Library.java) | Document-tree permission, bounded metadata scans, immutable catalog snapshots, per-request seekable streams, HTTP single-range handling and upload cleanup. |
| [Home](../app/src/main/java/dev/homeos/Home.java) and [Actions](../app/src/main/java/dev/homeos/Actions.java) | Shared note revisions, status, allowlisted device actions and loopback-only model requests. |
| [Dashboard](../app/src/main/assets/main.js) | Same interface on phone and browser. Native bridge for local actions and HTTPS calls for remote actions. |

The server is deliberately small and suitable for a few trusted clients. It accepts a subset of HTTP, uses a 12-second socket read timeout, streams files directly and does no transcoding. One upload and one model request can run at a time. The UI polls when visible. Library metadata is refreshed after uploads, phone startup or an explicit scan. Read-only folder access works for playback when the provider supports seeking. Uploads need create and rename support.

### Permissions and trust boundaries

- `INTERNET` and `ACCESS_NETWORK_STATE` provide sockets and Wi-Fi state. `CHANGE_NETWORK_STATE` satisfies the Android [connected-device foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device) prerequisite. HomeOS does not change system Wi-Fi settings. `POST_NOTIFICATIONS` exposes the foreground notification with its stop control.
- No broad storage, contacts, microphone or location permission. Speech recognition uses a system activity. The app requests offline preference, which the provider can ignore. Mini apps only run in remote browser frames. Never add a WebView navigation path to user-supplied HTML.
- The browser dashboard uses HTTPS. Cleartext is enabled for user-defined, same-subnet device POSTs and the local model endpoint. The handset stores model credentials, note and device URLs in app-private preferences. They are excluded from backups. Do not put high-value credentials into these fields.
- Expect a fresh installation to have a new self-signed certificate. Check the fingerprint before pairing. No public hosting, proxy, public DNS, automatic UPnP port mapping or internet access to this service is supported.
- When raising target SDK to 37+, implement and test the [Android local-network permission](https://developer.android.com/privacy-and-security/local-network-permission) before enabling discovery, device controls or listener startup.

## Player implementation

[players.js](../app/src/main/assets/players.js) and [players.css](../app/src/main/assets/players.css) are bundled in the APK and served from the same asset allowlist as the dashboard. The phone WebView and paired browsers can request the same indexed media and WebVTT files. The video player uses the platform decoder and native controls. Music reuses one audio element outside the dialog, so dashboard navigation preserves the active decoder. A WebChromeClient provides fullscreen support on Android. No additional permissions are needed.

Each client keeps its own local playlists, liked songs and movie positions. It drops playback on logout. The server never receives the private playlist names. Images and captions come from the selected shared folder. Browser storage is local to an origin. The music queue is transient.

## Preview verification

The 1.1 release build compiled. The release signature, APK alignment, manifest and bundled assets were checked. Release lint reported zero errors and three warnings. JavaScript is required by the bundled dashboard. Its origin is restricted and the local page forbids frames. The two free-space warnings refer to using currently usable space instead of estimating reclaimable application caches.

Automated checks cover code reuse and expiry, session expiry and revocation, failed-attempt limits, origin and header rejection, authorized downloads, full and partial reads, invalid ranges, upload names and byte integrity. DOM checks cover both UI modes, file filtering, favorites, player selection, note saving, device confirmation, isolated app launch selection and logout.

The 1.1 tests also cover two concurrent authenticated byte ranges against separate files, logout isolation and protected WebVTT delivery. The dashboard tests simulate playback events to check resume, skips, playlist edits, queue advance, shuffle, repeat, music during navigation, voice commands and cleanup. These tests do not measure concurrent decoder throughput.

Physical Pixel behavior, Android Keystore interoperability, visual layout, decoder support, sustained screen-off operation, the Termux model and real device webhooks still need hands-on testing. The demo lamp and model scripts are optional examples. See [HOW-TO.md](HOW-TO.md).
