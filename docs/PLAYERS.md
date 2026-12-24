# Movies, photos and music in HomeOS 1.3.1

[Set up your server](HOW-TO.md) · [Private access and backups](REMOTE-AND-BACKUP.md) · [Build and test](DEVELOPMENT.md)

The Pixel can play files directly from the folder you selected, even with sharing off. Other devices use the same library through a paired browser. Each device has independent playback controls.

## Update and connect

1. Finish any uploads or backups. Keep an independent backup of important files. If you have the signed HomeOS 1.0, 1.1 or 1.3.0 preview, open `HomeOS-1.3.1.apk` in **Files** and choose **Update**. Extract it first if you received a ZIP. This ARM64 build for Android 13+ includes the movie decoder, which makes the download larger. The package name and signing certificate match the earlier previews. If Android reports a conflict, check [signing and upgrades](DEVELOPMENT.md#signing-and-upgrades) before removing anything.
2. Open HomeOS on the Pixel, check the selected folder and tap **Library → Refresh**. Try the movie that previously failed. You can do this before starting the server.
3. For other devices, tap **Start sharing**. Join the same trusted Wi-Fi or [configure a private VPN](REMOTE-AND-BACKUP.md). Open the address shown on the Pixel, [verify its certificate and pair](HOW-TO.md#3-verify-the-phone-and-pair). Reload old tabs and pair again if prompted. A TV browser needs HTTPS, cookies and support for the media format.
4. Select **Library → Movies**, **Photos** or **Music**. **All files** also offers a compact list and downloads in paired browsers.

## Movies on the Pixel

Choose a poster or **Play movie**. The full-screen player uses the bundled LibVLC engine. You do not need to install VLC separately.

- Tap once to show or hide the controls. Double-tap the left or right edge to skip ten seconds, or the middle to pause or resume. Drag the timeline to seek.
- Use **Audio** and **Subtitles** to select available tracks. Tap **1×** to change playback speed from 0.5× to 2×. Swipe the bottom row sideways if necessary.
- Open **⋯ → Fill screen** to crop to the display, or **Fit to screen** to keep the entire frame. **Restart movie** starts from the beginning.
- Use Back to save your position in **Continue watching**. A completed film leaves that row. Tap the heart for **My list**. **Next** opens the next film in numeric filename order within the same folder. Number episodes to control this order.
- Leaving the app pauses the film. Returning may require tapping Play. Starting a film pauses music on that device.

### If a movie still fails

| Symptom | Try this |
| --- | --- |
| Black picture, audio only, or a decoder error | HomeOS retries in software on a playback error or when playback starts without video output. You can also tap **⋯ → Use software decoding**. If it says **Use automatic decoding**, software mode is already active. |
| Choppy playback or a warm phone | Switch back to automatic decoding. Software decoding uses more CPU. Try a lower-resolution copy if needed. |
| Silent picture | Check the media volume and select another track under **Audio**. |
| File cannot be read or seeking fails | Refresh the library. If the file changed or lives on a cloud drive, copy it to the selected local folder, check the size and refresh again. |
| Still cannot play | Try **⋯ → Open in another player** or **Try web player**. The same choices are available on a decode error. Opening another player grants it read access to this movie. |
| Only a paired browser fails | That browser decodes the original file. Try the download option with a compatible player or use a separate MP4 copy with H.264 video and AAC audio. If the session expired, pair again. |

For a useful bug report, include the exact message, the file extension, whether audio or video worked, and the codec and resolution shown under **⋯ → Media info** if available. You can leave out the filename and the movie itself. A container like MKV can carry several different codecs. Damaged and protected files may not play. HomeOS does not transcode remote streams.

## Photos

1. Select **Library → Photos**. Narrow the grid by folder or search and choose a sort order. Tap any thumbnail.
2. Tap the **‹** or **›** buttons, swipe left or right at the fitted size, or select a nearby thumbnail in the filmstrip. Navigation follows your filtered results and wraps at either end.
3. Tap **Full view** or tap the image once to hide the controls. Tap again to bring them back. On the Pixel, Back leaves full view first, then closes the viewer. Some browsers keep their system bars visible.
4. Double-tap or pinch to zoom. Drag to pan while zoomed. Use **Fit** to restore the whole image. Tap the heart to favorite it.
5. On a keyboard use **←** and **→**, **+** and **−**, **0** for Fit and **F** for full view. The mouse wheel also zooms.

The grid loads thumbnails on demand. If the original image cannot be displayed, HomeOS tries a JPEG preview with a maximum long edge of 2,560 pixels. The saved original is unchanged. If no preview is available, use **All files** in the paired browser to download the original.

## Music

- Choose a track, **Play** or **Shuffle**. **Now playing** shows the cover, title, artist, progress and playback controls. The displayed tracks, playlist or search results form your initial queue.
- Tap the heart to add a song to **Liked songs**. Use the queue-plus button to play a song next. The three-dot menu adds a track to a new or existing playlist. Deleting a playlist leaves the files in place.
- Tap **Queue** to see upcoming songs on a phone. Wider screens show the queue alongside the player. Jump to a song, remove a queued track, shuffle or cycle repeat through off, all and one. Large queues show a window around the current song.
- Close **Now playing** to keep listening while browsing. Tap the bottom bar’s title to expand it again. **Stop music** or the bar’s × ends playback. Reloading the page or signing out clears the queue.
- With a song active, try **Assistant** commands such as “Pause music”, “Resume music”, “Next song” or “Previous song”.

## Name your files

Optional artwork and subtitle files go beside the media. These examples are relative to the folder you chose on the Pixel.

| File | Purpose |
| --- | --- |
| `Movies/Coast/Coast.mkv` | Movie or episode |
| `Movies/Coast/Coast.jpg` | Artwork for this title |
| `Movies/Coast/Coast.vtt` | WebVTT subtitles on the Pixel and in supported browsers |
| `Movies/Coast/Coast.srt` | Alternative subtitles for the Pixel player |
| `Movies/Coast/poster.jpg` | Shared poster for videos in this folder |
| `Music/Evening/Artist - Track.mp3` | Artist and title from the filename |
| `Music/Evening/Artist - Track.jpg` | Artwork for one song |
| `Music/Evening/cover.jpg` | Shared album art for this folder |

Use JPG, PNG or WebP artwork and keep each image and subtitle file at or below 2 MiB. If both matching subtitle files exist, the Pixel selects the VTT file first. A matching image takes priority over the folder image. Otherwise the Pixel tries to extract a video frame or embedded album cover. If that fails, the dashboard draws a placeholder. No external artwork service is needed.

## What is shared

Each browser sees the files and previews permitted by its profile. Backup only sessions cannot play files. Favorites, playlists and movie positions stay in the app or browser profile where you saved them. They do not sync. A different browser, cleared site storage or a changed server address can give you a separate history. Use a private window on borrowed devices because browser data can remain after signing out.

Playback on other clients is independent. Music and browser video depend on the device’s web media support. Locked-screen and background behavior varies. The server sends the original bytes and does not synchronize devices or cast a screen.

## Quick two-device test

1. Play a film on the Pixel for 30 seconds. Seek, exit with Back and check **Continue watching**. Reopen the film and confirm it resumes.
2. Pair a second device and play a song. Open **Home** and check that the music bar stays visible.
3. Resume the movie on the Pixel. Verify that pausing it leaves music on the second device alone.
4. On the second device, open a photo and try both arrows and full view. Sign out and confirm a fresh library request requires pairing.
