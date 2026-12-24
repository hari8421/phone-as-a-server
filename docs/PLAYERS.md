# Movies and music in HomeOS 1.3

The Pixel serves files from your chosen folder. Open **Library → Movies** or **Library → Music** in the app or in a paired browser. Each client plays the original media locally. A laptop can play a song while another phone watches a film. No extra player app, cloud login or Termux installation is required.

## Update and connect

1. If you have the signed HomeOS 1.0 or 1.1 preview, finish uploads, stop sharing and open the signed 1.3 APK on the Pixel. Choose **Update**. It uses the same package and signing certificate with a higher version code. Keep your files backed up. If Android reports a signing conflict, stop and check the [signing notes](DEVELOPMENT.md#signing-and-upgrades) before uninstalling anything.
2. In the Pixel app, check the shared folder. Choose or refresh it if needed. Tap **Start sharing**.
3. On your other phone, laptop or compatible TV browser, join the same trusted Wi-Fi or [configure a private VPN](REMOTE-AND-BACKUP.md). Open the address shown on the Pixel, [verify the certificate and pair](HOW-TO.md#3-verify-the-phone-and-pair). Refresh an old tab to load the new dashboard. A TV browser must support HTTPS, cookies, the certificate check and your file formats.
4. Open **Library**. Select **Movies** for a poster grid or **Music** for your songs. **All files** still offers the compact list with download buttons in the paired browser.

## Name your files

For the best results, organize your own media like this. All paths below are inside your shared folder. You can play a movie or song with no additional artwork or subtitle files.

| File | Purpose |
| --- | --- |
| `Movies/Coast/Coast.mp4` | Movie or episode |
| `Movies/Coast/Coast.jpg` | Artwork for this title |
| `Movies/Coast/Coast.vtt` | Matching WebVTT subtitles |
| `Movies/Coast/poster.jpg` | Fallback poster for videos in this folder |
| `Music/Evening/Artist - Track.mp3` | Artist and title from the filename |
| `Music/Evening/Artist - Track.jpg` | Artwork for one song |
| `Music/Evening/cover.jpg` | Shared album art for this folder |

Use JPG, PNG or WebP images up to 2 MiB each. Each player first looks for artwork with the same base name as the media, then the folder image. It draws a fallback if neither exists. Keep images small for faster loading. Subtitle files must be WebVTT, up to 2 MiB and in the same folder with the same base name as the video. No artwork, music or catalogs are downloaded from streaming services.

## Movies

- Choose **Play movie** or a poster. The browser or Android WebView supplies play, pause, timeline, audio and supported fullscreen controls. Use the extra buttons to jump ten seconds in either direction, restart or choose a speed from 0.5× through 2×.
- Select the heart to save a film to **My list**. See **Favorites** for all saved files.
- Close a partly watched video to see it under **Continue watching**. Finished videos leave this row. Open the video and choose **Restart** to clear its position.
- When available, **Next in this folder** uses numeric filename order. Number episodes within one folder. Playback does not start the next video automatically.
- Choose MP4 with H.264 video and AAC audio for a first test. If playback fails, try a compatible copy. The Pixel does not transcode.

## Music

- Choose a track or tap **Play** or **Shuffle**. The current list, playlist or search result determines the initial queue. The heart adds a song to **Liked songs**. The queue-plus icon moves a song immediately after the current one.
- Open a song’s three-dot menu to add it to a new or existing playlist. Select a playlist above the track list to play its songs. Deleting a playlist leaves the files alone.
- Tap the song title in the bottom bar to open **Now playing**. Seek, pause, change tracks, shuffle, cycle repeat through off, all and one, or remove songs from the queue. The queue shows a window around the current song for large collections.
- Close **Now playing** to keep listening while you browse HomeOS. Use **Stop music** or the bottom bar’s × to clear playback. Starting video pauses music on that device. Reloading the page or signing out ends its queue.
- With a track active, try **Assistant** commands such as “Pause music”, “Resume music”, “Next song”, “Previous song” or “Stop music”.

## What is shared

Each browser sees the library and artwork permitted by its profile. Backup only sessions cannot play files. Playlists, favorites and movie positions stay in the current app or browser profile. Profile storage in browsers is separate in 1.3. Old unscoped 1.1 browser history is not imported. History does not sync. A different browser, cleared site storage or a changed server address can have different history. Browser data can remain after signing out. Use a private window on borrowed devices.

Playback is independent, with no synchronized watch party, casting or control of other players. Background and locked-screen playback depends on the browser and Android. Keep the player open during your first test. Performance depends on Wi-Fi throughput, file bitrate, device codecs and available server resources.

## Quick two-device test

1. On device A, play a movie for 30 seconds. Seek ahead, close it and check **Continue watching**.
2. On the Pixel, select **Guest code**. Pair device B and play a song. Open **Home** and check that the music bar stays visible.
3. Resume the movie on A. Verify that pausing it leaves the music on B alone.
4. Sign out of A. On B, select the next track. Stop sharing on the Pixel and check that new requests on both clients fail after any buffered media runs out.
