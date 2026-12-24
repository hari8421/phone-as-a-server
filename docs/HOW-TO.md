# Turn a Pixel into a HomeOS server

**First goal** — play one song from the Pixel on a laptop. You need a Pixel or another phone running Android 13 or newer, your own private Wi-Fi, a second device with a modern browser and a test song. No root, SIM, computer running in the background, account or Termux is needed for this part.

[Install](#1-install-homeos) · [Select a folder](#2-share-one-folder) · [Pair](#3-verify-the-phone-and-pair) · [Transfer and play](#4-play-and-transfer-files) · [Apps](#5-run-mini-apps) · [Devices](#6-control-a-device) · [Voice](#7-use-the-assistant) · [Local AI](#8-optional-local-model) · [Checks](#9-test-before-relying-on-it) · [Troubleshooting](#troubleshooting)

For **private remote access, VPN, profiles, photo backups, file management and health**, see the [step-by-step Server guide](REMOTE-AND-BACKUP.md). Start with the Wi-Fi test below. Switching network modes requires stopping sharing and pairing again.

## 1. Install HomeOS

- Update Android and Android System WebView. If using a Pixel 6a, review [Google’s battery notice](https://support.google.com/pixelphone/answer/16340779) before using it for long periods. Avoid a hot or enclosed location. If you see swelling or a temperature warning, stop using the phone and follow [Google’s temperature guidance](https://support.google.com/pixelphone/answer/15679416).
- If upgrading from the signed 1.0, 1.1 or 1.3.0 preview, [check the update steps](PLAYERS.md#update-and-connect). Use the signed preview supplied with this project or [build a copy yourself](DEVELOPMENT.md). The repository contains source code. No signing keys or APKs are checked in.
- For an ARM64 phone such as the Pixel 6a, download `HomeOS-1.3.1.apk` on the server phone. If you received a ZIP, extract it in **Files** first. Open the APK in Files and review the Android installation prompt. Choose **Update** if HomeOS is already installed. If Android asks for permission to install from this source, only allow it for the installer you trust and turn that permission off after installing. Keep Play Protect on.
- Open **HomeOS**. You should see your phone model, **Sharing off**, free space, battery percentage and battery temperature.

<details>
<summary>Verify the preview download on a computer</summary>

The SHA-256 of the 1.3.1 ARM64 preview APK is `65078389189c5009be33586dc8577abde03f05d275183c65c61b4a0245fa7b0b`. Run `sha256sum HomeOS-1.3.1.apk` on Linux, `shasum -a 256 HomeOS-1.3.1.apk` on macOS or `Get-FileHash .\HomeOS-1.3.1.apk` in PowerShell. Compare all digits. A locally built APK will differ.

The APK checksum verifies a download. The HTTPS fingerprint in step 3 identifies your particular phone. They are different values.
</details>

## 2. Share one folder

1. In the phone’s **Files** app, create **Internal storage → HomeOS**. Create optional subfolders named Movies, Music and Photos. Copy a short MP3 into Music and an H.264/AAC MP4 into Movies. Use copies while testing.
2. In HomeOS, tap **Choose folder**, navigate into HomeOS and select **Use this folder → Allow**. The Android document picker grants access to that directory and its descendants. Avoid roots, Downloads, cloud providers and folders with private documents.
3. Tap **Library**. You should see the files. Tap a song to test local playback. Go back to **Home** to see the compact player. Tap × on the music bar to stop.
4. Connect the phone and laptop to the same trusted Wi-Fi subnet. Disconnect the server VPN for Wi-Fi only mode. Tap **Start sharing**. Allow notifications to get a quick stop control. The server is ready when **Server online** and an HTTPS address appear under **Browser access**.

The starting code gives read-only Guest access to shared files, including downloads. A Personal folder and a Backup only folder stay outside that shared view. For uploads or the household note, [choose a profile](REMOTE-AND-BACKUP.md#2-create-a-profile) before pairing.

## 3. Verify the phone and pair

1. On the laptop, type the **exact address shown by the phone**, including `https://` and `:8443`. For example, `https://192.168.1.42:8443` is only an example. Keep the Pixel nearby.
2. HomeOS makes a self-signed certificate on this phone. Expect a certificate warning. On the phone, expand **Verify certificate before pairing**. In the browser’s certificate viewer, inspect the server certificate’s **SHA-256 fingerprint**. Compare every hexadecimal digit, ignoring colons and capitalization. Continue only if they match and this is your own trusted network.
3. If the browser hides the fingerprint, try desktop Firefox’s certificate viewer or inspect the server from a trusted computer with OpenSSL. Substitute the address from the phone in this command.

   ```sh
   openssl s_client -connect 192.168.1.42:8443 </dev/null 2>/dev/null | openssl x509 -noout -fingerprint -sha256
   ```

   If you cannot verify the certificate or the values differ, stop. Never install a root certificate or switch off browser security for HomeOS.
4. On the pairing page, enter the **eight digits** from the Pixel without spaces. Tap **Connect to HomeOS**. The browser should show the profile name and its permitted library. The code disappears on the phone after use.
5. For another read-only guest, tap **Guest code** on the phone. For a named user, choose **Server → People → Pair** beside their profile. A code lasts five minutes and works once. Six incorrect attempts in a minute temporarily block pairing. Up to 24 sessions can exist, normally for up to 12 hours. You can trust a named browser for up to 30 days. A new code leaves existing browsers signed in.
6. Use **Server → People → Revoke** for one session or the browser’s **Sign out** icon. To disconnect everyone, tap **Stop sharing** on the Pixel or the notification. This also revokes backup senders, disables recovery and resets uploads. It cannot recall downloaded files or erase data already buffered on a client.

Never forward port 8443 on the router. A guest Wi-Fi network may isolate devices. For remote use, [switch to VPN mode](REMOTE-AND-BACKUP.md#1-choose-how-the-pixel-is-reachable). In Wi-Fi mode the server stops on a network change. If the phone changes network or IP, check the screen and manually start sharing again. A DHCP reservation in your router can keep the address stable.

## 4. Play and transfer files

**[Read the player guide](PLAYERS.md)** for upgrading, decoder troubleshooting, photo gestures, artwork, subtitles, queue controls and testing two clients.

| Task | Steps |
| --- | --- |
| Play a movie on the Pixel | Open **Library → Movies** and tap a poster. **⋯ → Use software decoding** retries a difficult file. Use **Audio** or **Subtitles** to change tracks. |
| Browse pictures | Under **Library → Photos**, tap a thumbnail, swipe or use the arrows and tap **Full view**. Pinch to zoom and use **Fit** to reset. |
| Play songs | Tap a song under **Library → Music**. Open **Queue** on a small screen to see upcoming tracks. Close **Now playing** to continue listening in the mini player. |
| Stream | On the laptop, open **Library → Music** and select the MP3. Try **Movies** and drag the playback slider. The selected browser plays the media. |
| Find a file | Search by name or subfolder, sort by name, size or newest, or tap the star. Favorites and movie positions stay in that app or browser profile. |
| Upload from a laptop | Pair a Contributor, Household or Personal folder profile. On the phone, enable **Home → Browser access → Allow browser uploads**. Refresh the laptop page, tap **Upload** and select files. Check the new files in Files on the Pixel. Turn uploads off afterwards. |
| Download | In the paired browser, use the download arrow next to a file. A download keeps the original bytes. |
| Copy large collections | Use a USB data cable and Android file transfer to copy directly into the chosen folder, then tap **Library → Refresh**. |
| Change access | **Stop sharing → Change folder** or **Remove access**. Removing access leaves the files in place. Use **Library → All files → •••** to move, rename or trash files. See [folders, restore and QR links](REMOTE-AND-BACKUP.md#4-manage-files-and-share-a-qr-code). |

The Pixel app includes LibVLC for movies. Paired browsers use their own decoders. Start with MP3 or MP4 containing H.264 video and AAC audio. If a browser cannot decode a movie, download the original for another player or try a compatible copy. The server does not transcode media. Use **Stop music** to end playback.

The index covers up to 3,000 files, the root plus five subfolder levels and 250 directories. Hidden names and files of unknown size are skipped. Only known media extensions get a player. Browser uploads go into the selected root or a Personal folder, one at a time, with a 16 GiB per-file cap and a 512 MiB internal free-space reserve. Use a new name if a file exists. A failed upload may leave a `HomeOS-part-…` file after a crash. Check that no transfer is running before cleaning it up in Files. Start with internal storage because external providers differ in seeking and rename support.

## 5. Run mini apps

- **Apps → Household note** stores a text note for the owner and Household profiles. Save it, open another browser and try **Reload**. Reload discards unsaved edits. If someone saved first, copy your changes elsewhere before reloading.
- Download [Focus.html](../examples/Focus.html) using GitHub’s **Download raw file** button. Place it in your shared folder. Tap **Library → Refresh**. In a paired browser, open **Apps → Focus.html → Launch**. Choose a duration and tap **Start**.
- To add your own tool, put HTML, inline JavaScript and CSS in one `.html` file no larger than 1 MiB. The Pixel serves it and the browser runs it in a sandbox with scripts allowed. Design it without network access, storage, external packages or navigation. Launch only files you trust. Never enter credentials. The Android view deliberately excludes mini-app execution to keep uploaded code away from phone controls.

## 6. Control a device

Use **Wi-Fi only** mode for device actions. The owner and Household profiles can invoke saved actions. A compatible device or hub must accept **HTTP POST** requests with an empty JSON object (`{}`) at separate on and off URLs. Only the server phone can register targets. Use low-risk actions on an isolated, trusted network. These webhook calls are unencrypted. Avoid passwords, physical access controls, heaters or safety-critical equipment.

**Try a simulated lamp first.** On a laptop with Python 3, download [demo_light.py](../examples/demo_light.py). Replace the address below with the laptop’s private Wi-Fi IPv4 address. The test prints messages and changes no hardware.

```sh
python3 demo_light.py 192.168.1.20
```

On the Pixel, open **Devices → Add device**. Enter `Desk lamp` and copy the two URLs printed by the script, for example `http://192.168.1.20:9020/lamp/on` and `http://192.168.1.20:9020/lamp/off`. Save, choose **Turn on** and confirm. Look for `Demo lamp ON` on the laptop. Try **Turn off** from a paired Household browser. Press Ctrl+C on the laptop and remove the demo device on the Pixel.

For a real integration, use your device or hub’s supported POST URLs. Numeric private IPv4 addresses must be on the phone’s active Wi-Fi subnet. No hostnames, redirects, arbitrary request bodies, custom headers, device discovery or state polling. A success message means the endpoint accepted the request. The confirmation is a UI safeguard. A paired API client with a valid Household session can invoke a registered action directly.

## 7. Use the assistant

Open **Assistant** and type a request. Tap the microphone for one utterance, or select **Read replies aloud**. Try these exact phrases.

| Say or type | Result |
| --- | --- |
| “Battery status” | Reads the battery percentage and temperature. |
| “How much space is free?” | Shows free internal storage. |
| “Play music” | Opens the first music track on the requesting device. |
| “Play sunrise” | Opens the first movie or song with “sunrise” in the filename. |
| “Show movies” | Opens the movies filter. |
| “Turn on Desk lamp” | Asks you to confirm a registered action. |

There is no always-listening microphone. On Android the app requests offline recognition where supported. The recognizer, browser or speech engine may use an online provider. Use typed input with speech output off for private prompts. Built-in commands use simple English matching and require no model. No AI response is executed as a command.

## 8. Optional local model

Skip this section for media, notes, devices and built-in voice commands. For short, independent questions, the phone app can call a separately running llama.cpp server on the same phone. A small model can make mistakes. Do not use it for important decisions.

1. Install [Termux](https://f-droid.org/packages/com.termux/) on the Pixel. Review [model.sh](../examples/model.sh). The helper downloads a roughly 491 MB [Qwen2.5 0.5B Instruct Q4_K_M model](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/blob/main/qwen2.5-0.5b-instruct-q4_k_m.gguf), verifies its published SHA-256 and creates a random API key under Termux’s private home. Review the model license before downloading.
2. In Termux, run these commands one at a time. Inspect the downloaded script before running it. Never store the key in the shared folder.

   ```sh
   pkg update
   pkg install curl coreutils llama-cpp
   command -v llama-server
   cd ~
   curl -fL https://raw.githubusercontent.com/hari8421/phone-as-a-server/fix/pixel-movie-playback/examples/model.sh -o model.sh
   cat model.sh
   bash model.sh setup
   bash model.sh key
   ```

3. Copy the key privately. In the Pixel app, open **Assistant → Set up model**. Enter the key and a short instruction such as “Answer in two sentences. Use plain English.” Tap **Save**. The app stores these settings privately. Clear copied secrets from the clipboard.
4. In Termux run `bash ~/model.sh start`. Wait until the server is listening. It uses `127.0.0.1:8082`, one request at a time, two CPU threads and a 2,048-token context. Keep it on loopback. Only the owner and Household profiles can send model prompts through HomeOS.
5. Ask “Suggest three names for a garden.” If it works, test a voice question. Requests are single-turn, with up to 1,200 input characters, 160 output tokens and a 90-second read timeout.
6. Press Ctrl+C in Termux when finished to release memory. To remove the app’s key, use **Assistant → Settings → Disconnect**. Disconnecting does not stop the separate Termux process. To use it later, start the process again.

If the package lacks `llama-server`, see [upstream Android build instructions](https://github.com/ggml-org/llama.cpp/blob/master/docs/android.md). Build the `llama-server` target and put its binary directory on your Termux `PATH`. The [server must support API key files](https://github.com/ggml-org/llama.cpp/blob/master/tools/server/README.md). If the model checksum differs, stop and check the upstream file. Do not disable verification.

## 9. Test before relying on it

- [ ] On the Pixel, play a movie that failed before, switch decoding mode, rotate the phone, change tracks and return with Back. Check that it resumes in the same place.
- [ ] Try swiping between two photos, zooming, panning and exiting full view. Start music, adjust the queue and check the mini player while browsing.
- [ ] On another device, play a small movie, seek to the middle and compare a downloaded copy with the original.
- [ ] Lock the phone for ten minutes. Confirm another device can still open a file. Repeat with your normal charging and Wi-Fi setup.
- [ ] Confirm a private browser window gets a pairing screen. Check that the old code fails after pairing.
- [ ] Pair a Contributor profile, enable browser uploads, upload one small file, turn uploads off and refresh the browser. Check that the upload action disappears.
- [ ] Stop sharing. A fresh browser request should fail. Start again and verify a new code is required.
- [ ] Test leaving Wi-Fi. Restart sharing manually on the trusted network. Do the same after a reboot.
- [ ] For VPN access, [test over mobile data](REMOTE-AND-BACKUP.md#recommended-setup-with-tailscale) and check that disabling the client VPN blocks new requests.
- [ ] Revoke a session under People. Confirm the next request needs a new code. Test a small backup twice and verify the copy in Android Files.

Watch battery temperature during long sessions. Stop intensive jobs if Android reports heat. New model requests are blocked at severe thermal status, but HomeOS cannot stop an already running Termux process. Back up important files independently and copy out any note you want to keep before clearing app data or uninstalling. The selected files live outside the app. The note, device list, app preferences and HTTPS identity do not.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| The phone shows no address | Connect to private IPv4 Wi-Fi, check for a VPN or another service on port 8443, and start sharing with HomeOS visible. |
| Address times out | Use the current HTTPS address. In Wi-Fi mode, both devices must be on the same subnet, with client isolation off. For VPN mode, check [remote troubleshooting](REMOTE-AND-BACKUP.md#if-remote-access-fails). Check the Wi-Fi indicator and server notification. |
| Warning or fingerprint mismatch | Stop before pairing. Recheck the phone address and compare the full certificate fingerprint. Reinstalling the app creates a new certificate. |
| Code rejected | Use **Guest code** or **People → Pair** for the correct profile, enter eight digits, and enable cookies. Wait one minute after repeated errors. Restart sharing to revoke stale sessions. |
| No picture or a codec message | On the Pixel try **⋯ → Use software decoding**. Check [movie troubleshooting](PLAYERS.md#if-a-movie-still-fails) for browser and file-access issues. |
| Empty list or failed seek | Choose local storage again, try a smaller folder, refresh, and check the format. Some cloud documents have no stable size or seek support. |
| Upload rejected | Check upload permission, free space, name conflicts and provider write access. Use the Files app for large transfers. |
| Sharing stops when locked | Check Android’s battery settings for HomeOS and allow background use if appropriate. Keep notifications enabled. Android may still end the service. |
| Speech does nothing | Use the phone’s system speech service, check language and microphone access, or type instead. Some browsers restrict speech on self-signed sites. |
| AI is configured but offline | Check the Termux process, model load, API key and port. “Configured” means a key is saved. |
| Installation conflicts with another build | Updates require the same signing key. Read [signing and upgrades](DEVELOPMENT.md#signing-and-upgrades) before uninstalling. |
