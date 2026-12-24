package dev.homeos;

import android.app.*;
import android.content.*;
import android.graphics.Insets;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.util.VLCVideoLayout;

/** The owner launches this private activity with one indexed document. No server URL or token. */
public final class MovieActivity extends Activity {
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final Runnable hide = () -> show(false);
  // Bound the wait for a decoder that never reports Playing or an error.
  private final Runnable openingTimeout =
      () -> {
        if (this.active && this.foreground && this.session != null && !this.playing)
          playbackFailure();
      };
  private final Runnable checkFrames =
      () -> {
        if (this.foreground
            && this.playing
            && this.session != null
            && !this.video
            && this.session.player.isPlaying()) playbackFailure();
      };
  private VLCVideoLayout surface;
  private View controls, busy;
  private TextView elapsed, duration;
  private SeekBar seek;
  private ImageButton play;
  private AudioManager audio;
  private AudioFocusRequest focus;
  private AlertDialog popup;
  private Session session;
  private int generation;
  private boolean active, foreground, playing, software, video, dragging, ended, fit = true;
  private boolean started, pausedForBackground;
  private long at, length;
  private float speed = 1;

  private static final class Session {
    LibVLC engine;
    ParcelFileDescriptor file;
    File caption;
    MediaPlayer player;

    void release() {
      if (player != null) {
        player.stop();
        player.release();
      }
      if (file != null)
        try {
          file.close();
        } catch (IOException ignored) {
        }
      if (engine != null) engine.release();
      if (caption != null) caption.delete();
    }
  }

  @Override
  protected void onCreate(Bundle saved) {
    super.onCreate(saved);
    if (getIntent().getData() == null || !"content".equals(getIntent().getData().getScheme())) {
      finish();
      return;
    }
    Window window = getWindow();
    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    window.setDecorFitsSystemWindows(false);
    setContentView(R.layout.movie);
    surface = findViewById(R.id.movieSurface);
    controls = findViewById(R.id.controls);
    controls.setOnApplyWindowInsetsListener(
        (v, w) -> {
          Insets i =
              w.getInsets(WindowInsets.Type.displayCutout() | WindowInsets.Type.systemBars());
          v.setPadding(i.left, i.top, i.right, i.bottom);
          return w;
        });
    audio = getSystemService(AudioManager.class);
    focus =
        new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build())
            .setOnAudioFocusChangeListener(
                change -> {
                  if (change < 0) pauseMovie();
                },
                ui)
            .build();
    setVolumeControlStream(AudioManager.STREAM_MUSIC);
    busy = findViewById(R.id.loadingMovie);
    ((TextView) findViewById(R.id.movieName)).setText(getIntent().getStringExtra("name"));
    elapsed = findViewById(R.id.currentTime);
    duration = findViewById(R.id.totalTime);
    play = findViewById(R.id.moviePlay);
    at = saved == null ? getIntent().getLongExtra("resume", 0) : saved.getLong("at");
    if (saved != null) {
      software = saved.getBoolean("software");
      speed = saved.getFloat("speed", 1);
    }
    findViewById(R.id.leave).setOnClickListener(v -> leave("close"));
    findViewById(R.id.options).setOnClickListener(v -> options());
    play.setOnClickListener(v -> toggle());
    findViewById(R.id.rewind).setOnClickListener(v -> jump(at - 10000));
    findViewById(R.id.forward).setOnClickListener(v -> jump(at + 10000));
    findViewById(R.id.nextFilm)
        .setVisibility(getIntent().getBooleanExtra("next", false) ? View.VISIBLE : View.GONE);
    findViewById(R.id.nextFilm).setOnClickListener(v -> leave("next"));
    findViewById(R.id.speed).setOnClickListener(v -> rates());
    findViewById(R.id.soundTracks).setOnClickListener(v -> tracks(true));
    findViewById(R.id.captionTracks).setOnClickListener(v -> tracks(false));
    getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, () -> leave("close"));
    seek = findViewById(R.id.movieSeek);
    seek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar bar) {
            dragging = true;
            ui.removeCallbacks(hide);
          }

          public void onProgressChanged(SeekBar bar, int pos, boolean user) {
            if (user) elapsed.setText(Playback.time(length * pos / 10000));
          }

          public void onStopTrackingTouch(SeekBar bar) {
            dragging = false;
            jump(length * bar.getProgress() / 10000);
          }
        });
    View touch = findViewById(R.id.gestures);
    touch.setOnClickListener(v -> show(controls.getVisibility() != View.VISIBLE));
    GestureDetector gestures =
        new GestureDetector(
            this,
            new GestureDetector.SimpleOnGestureListener() {
              @Override
              public boolean onDown(MotionEvent e) {
                return true;
              }

              @Override
              public boolean onSingleTapConfirmed(MotionEvent e) {
                return touch.performClick();
              }

              @Override
              public boolean onDoubleTap(MotionEvent e) {
                float fraction = e.getX() / Math.max(1, touch.getWidth());
                if (fraction < 0.36) jump(at - 10000);
                else if (fraction > 0.64) jump(at + 10000);
                else toggle();
                return true;
              }
            });
    touch.setOnTouchListener((v, e) -> gestures.onTouchEvent(e));
    refresh();
  }

  private void immersive() {
    WindowInsetsController c = getWindow().getInsetsController();
    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    c.hide(WindowInsets.Type.systemBars());
  }

  private void show(boolean visible) {
    ui.removeCallbacks(hide);
    controls.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
    if (visible
        && playing
        && !dragging
        && popup == null
        && !getSystemService(android.view.accessibility.AccessibilityManager.class)
            .isTouchExplorationEnabled()) ui.postDelayed(hide, 3700);
  }

  private void refresh() {
    if (!dragging) {
      elapsed.setText(Playback.time(at));
      duration.setText(length > 0 ? Playback.time(length) : "–:––");
      seek.setProgress(length > 0 ? (int) (at * 10000 / length) : 0);
    }
    seek.setEnabled(length > 0 && session != null && !ended && session.player.isSeekable());
    play.setImageResource(playing ? R.drawable.movie_pause : R.drawable.movie_play);
    play.setContentDescription(getString(playing ? R.string.cinema_pause : R.string.cinema_play));
    ((Button) findViewById(R.id.speed)).setText(speedLabel(speed));
    surface.setKeepScreenOn(playing);
  }

  private void leave(String action) {
    if (isFinishing()) return;
    setResult(
        RESULT_OK,
        new Intent()
            .putExtra("id", getIntent().getStringExtra("id"))
            .putExtra("at", ended ? 0L : started ? at : -1L)
            .putExtra("total", length)
            .putExtra("action", action));
    finish();
  }

  @Override
  protected void onStart() {
    super.onStart();
    if (!isFinishing()) {
      active = true;
      start();
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    foreground = true;
    if (!isFinishing()) immersive();
  }

  @Override
  protected void onPause() {
    foreground = false;
    pausedForBackground = true;
    pauseMovie();
    if (audio != null) audio.abandonAudioFocusRequest(focus);
    super.onPause();
  }

  @Override
  protected void onStop() {
    active = false;
    if (popup != null) popup.dismiss();
    release();
    super.onStop();
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    state.putLong("at", at);
    state.putBoolean("software", software);
    state.putFloat("speed", speed);
    super.onSaveInstanceState(state);
  }

  @Override
  protected void onDestroy() {
    ui.removeCallbacks(hide);
    ui.removeCallbacks(checkFrames);
    io.shutdown();
    super.onDestroy();
  }

  private void release() {
    generation++;
    ui.removeCallbacks(openingTimeout);
    ui.removeCallbacks(checkFrames);
    ui.removeCallbacks(hide);
    Session old = session;
    session = null;
    playing = false;
    video = false;
    if (old != null) {
      old.player.setEventListener(null);
      old.player.detachViews();
      io.execute(old::release);
    }
    if (surface != null) surface.setKeepScreenOn(false);
  }

  // Copy only the small matching sidecar. The movie stays on its original file descriptor.
  private File readCaption() {
    Uri uri = getIntent().getParcelableExtra("caption", Uri.class);
    if (uri == null) return null;
    File dest = null;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      if (in == null) return null;
      String end =
          getIntent().getStringExtra("captionName").toLowerCase(Locale.ROOT).endsWith(".srt")
              ? ".srt"
              : ".vtt";
      dest = File.createTempFile("film-", end, getCacheDir());
      try (OutputStream out = new FileOutputStream(dest)) {
        byte[] buf = new byte[16384];
        int size = 0, n;
        while ((n = in.read(buf)) != -1) {
          size += n;
          if (size > 2 * 1024 * 1024) throw new IOException();
          out.write(buf, 0, n);
        }
      }
      return dest;
    } catch (IOException | RuntimeException unavailable) {
      if (dest != null) dest.delete();
      return null;
    }
  }

  private void start() {
    if (!active || isFinishing()) return;
    release();
    int attempt = generation;
    ended = false;
    restored = false;
    busy.setVisibility(View.VISIBLE);
    play.setVisibility(View.INVISIBLE);
    show(true);
    refresh();
    io.execute(
        () -> {
          Session next = new Session();
          boolean opened = false;
          try {
            next.file = getContentResolver().openFileDescriptor(getIntent().getData(), "r");
            if (next.file == null) throw new IOException();
            long size = next.file.getStatSize();
            if (size >= 0 && size != getIntent().getLongExtra("size", -1)) throw new IOException();
            opened = true;
            next.caption = readCaption();
            next.engine =
                new LibVLC(
                    getApplicationContext(),
                    new ArrayList<>(
                        List.of("--no-video-title-show", "--android-display-chroma=RV32")));
            ui.post(
                () -> {
                  if (generation != attempt || !active || isFinishing()) {
                    if (!io.isShutdown()) io.execute(next::release);
                    else new Thread(next::release).start();
                    return;
                  }
                  try {
                    attach(next);
                  } catch (RuntimeException | LinkageError e) {
                    if (session != next) io.execute(next::release);
                    playbackFailure();
                  }
                });
          } catch (IOException | RuntimeException | LinkageError error) {
            next.release();
            boolean engineError = opened;
            ui.post(
                () -> {
                  if (active && generation == attempt) failure(engineError);
                });
          }
        });
  }

  private void attach(Session next) {
    MediaPlayer player = next.player = new MediaPlayer(next.engine);
    session = next;
    player.attachViews(surface, null, true, false);
    Media m = new Media(next.engine, next.file.getFileDescriptor());
    try {
      m.addOption(":no-sub-autodetect-file");
      m.setHWDecoderEnabled(!software, false);
      if (software) m.addOption(":avcodec-hw=none");
      if (next.caption != null)
        m.addSlave(
            new IMedia.Slave(IMedia.Slave.Type.Subtitle, 4, Uri.fromFile(next.caption).toString()));
      player.setMedia(m);
    } finally {
      m.release();
    }
    player.setEventListener(
        e -> {
          if (active && session == next) event(e);
        });
    if (!fit) player.setVideoScale(MediaPlayer.ScaleType.SURFACE_FIT_SCREEN);
    if (foreground && !pausedForBackground) playMovie();
    else showReady();
  }

  private void showReady() {
    ui.removeCallbacks(openingTimeout);
    busy.setVisibility(View.GONE);
    play.setVisibility(View.VISIBLE);
    refresh();
    show(true);
  }

  private void event(MediaPlayer.Event event) {
    switch (event.type) {
      case MediaPlayer.Event.Playing -> {
        if (!foreground || pausedForBackground) {
          session.player.pause();
          return;
        }
        playing = true;
        session.player.setRate(speed);
        length = Math.max(length, session.player.getLength());
        restorePosition();
        showReady();
        ui.removeCallbacks(checkFrames);
        ui.postDelayed(checkFrames, 10000);
      }
      case MediaPlayer.Event.LengthChanged -> {
        length = Math.max(0, event.getLengthChanged());
        restorePosition();
        refresh();
      }
      case MediaPlayer.Event.SeekableChanged -> {
        restorePosition();
        refresh();
      }
      case MediaPlayer.Event.TimeChanged -> {
        if (playing && !dragging && restored && event.getTimeChanged() >= 0) {
          at = event.getTimeChanged();
          started = true;
          refresh();
        }
      }
      case MediaPlayer.Event.Vout -> {
        if (event.getVoutCount() > 0) video = true;
      }
      case MediaPlayer.Event.Paused -> {
        playing = false;
        ui.removeCallbacks(checkFrames);
        showReady();
      }
      case MediaPlayer.Event.EndReached -> {
        playing = false;
        ended = true;
        at = 0;
        started = true;
        showReady();
        if (getIntent().getBooleanExtra("next", false)) {
          choose(
              "Finished",
              new String[] {"Play next", "Replay", "Back to library"},
              i -> {
                if (i == 0) leave("next");
                else if (i == 1) toggle();
                else leave("close");
              });
        }
      }
      case MediaPlayer.Event.EncounteredError -> playbackFailure();
    }
  }

  private boolean restored;

  private void restorePosition() {
    if (restored || !playing) return;
    if (at > 0 && length <= 0) return;
    if (at > 0 && !session.player.isSeekable()) return;
    restored = true;
    at = Playback.resume(at, length);
    if (at > 0) session.player.setTime(at);
  }

  private void playbackFailure() {
    if (!active || isFinishing() || !foreground) return;
    if (!software) {
      software = true;
      toast("Retrying with software decoding…");
      start();
    } else failure(true);
  }

  private void failure(boolean opened) {
    if (!active || isFinishing()) return;
    release();
    showReady();
    String title =
        opened
            ? "This movie could not be decoded"
            : "Could not read this file. Refresh the library or check folder access.";
    choose(
        title,
        new String[] {"Retry", "Open in another player", "Try web player", "Back to library"},
        i -> {
          if (i == 0) {
            pausedForBackground = false;
            start();
          }
          if (i == 1) external();
          if (i == 2) leave("web");
          if (i == 3) leave("close");
        });
  }

  private void external() {
    pauseMovie();
    Uri uri = getIntent().getData();
    Intent view =
        new Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, getIntent().getType())
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    view.setClipData(ClipData.newRawUri("Movie", uri));
    try {
      startActivity(Intent.createChooser(view, "Open movie with"));
    } catch (ActivityNotFoundException | SecurityException unavailable) {
      toast("Cannot open a player. Check file permissions.");
    }
  }

  private void playMovie() {
    if (session == null || !foreground) return;
    if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
      toast("Audio is busy. Try play again.");
      showReady();
      return;
    }
    pausedForBackground = false;
    ui.removeCallbacks(openingTimeout);
    ui.postDelayed(openingTimeout, 20000);
    session.player.play();
  }

  private void pauseMovie() {
    ui.removeCallbacks(openingTimeout);
    ui.removeCallbacks(checkFrames);
    if (session != null && session.player.isPlaying()) session.player.pause();
    if (session != null) {
      busy.setVisibility(View.GONE);
      play.setVisibility(View.VISIBLE);
    }
    playing = false;
    if (controls != null) {
      refresh();
      show(true);
    }
  }

  private void toggle() {
    if (playing) pauseMovie();
    else if (ended || session == null) {
      at = ended ? 0 : at;
      pausedForBackground = false;
      start();
    } else playMovie();
  }

  private void jump(long target) {
    if (session == null || ended || length <= 0 || !session.player.isSeekable()) return;
    at = Playback.seek(target, length);
    session.player.setTime(at);
    refresh();
    show(true);
  }

  private void choose(String title, String[] labels, java.util.function.IntConsumer select) {
    if (popup != null) popup.dismiss();
    ui.removeCallbacks(hide);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(labels, (d, i) -> select.accept(i))
            .setNegativeButton("Cancel", null)
            .create();
    popup = dialog;
    dialog.setOnDismissListener(
        d -> {
          if (popup == dialog) {
            popup = null;
            if (active && !isFinishing()) {
              immersive();
              show(true);
            }
          }
        });
    dialog.show();
  }

  private void tracks(boolean sound) {
    if (session == null) return;
    MediaPlayer player = session.player;
    MediaPlayer.TrackDescription[] tracks = sound ? player.getAudioTracks() : player.getSpuTracks();
    if (tracks == null || tracks.length == 0) {
      toast(sound ? "No audio tracks found." : "No subtitles found.");
      return;
    }
    int current = sound ? player.getAudioTrack() : player.getSpuTrack();
    String[] labels = new String[tracks.length];
    for (int i = 0; i < tracks.length; i++) {
      MediaPlayer.TrackDescription t = tracks[i];
      labels[i] =
          (t.id == current ? "✓  " : "")
              + (t.id == -1 ? "Off" : t.name == null ? "Track " + (i + 1) : t.name);
    }
    choose(
        sound ? "Audio tracks" : "Subtitles",
        labels,
        i -> {
          if (session == null || session.player != player) return;
          if (sound) player.setAudioTrack(tracks[i].id);
          else player.setSpuTrack(tracks[i].id);
        });
  }

  private static String speedLabel(float rate) {
    return (rate == 1 ? "1" : Float.toString(rate)) + "×";
  }

  private void rates() {
    float[] rates = {0.5f, 0.75f, 1, 1.25f, 1.5f, 2};
    String[] labels = new String[rates.length];
    for (int i = 0; i < rates.length; i++)
      labels[i] = (speed == rates[i] ? "✓  " : "") + speedLabel(rates[i]);
    choose(
        "Playback speed",
        labels,
        i -> {
          speed = rates[i];
          if (session != null) session.player.setRate(speed);
          refresh();
        });
  }

  private void options() {
    choose(
        "Playback options",
        new String[] {
          software ? "Use automatic decoding" : "Use software decoding",
          fit ? "Fill screen" : "Fit to screen",
          "Restart movie",
          "Media info",
          "Open in another player",
          "Try web player"
        },
        i -> {
          switch (i) {
            case 0 -> {
              software = !software;
              pausedForBackground = false;
              start();
            }
            case 1 -> {
              fit = !fit;
              if (session != null)
                session.player.setVideoScale(
                    fit
                        ? MediaPlayer.ScaleType.SURFACE_BEST_FIT
                        : MediaPlayer.ScaleType.SURFACE_FIT_SCREEN);
            }
            case 2 -> {
              at = 0;
              started = true;
              pausedForBackground = false;
              start();
            }
            case 3 -> info();
            case 4 -> external();
            case 5 -> leave("web");
          }
        });
  }

  private void info() {
    StringBuilder details =
        new StringBuilder(getIntent().getStringExtra("name"))
            .append("\n\n")
            .append(software ? "Software decoding" : "Automatic decoding")
            .append(" · ")
            .append(Playback.time(length));
    IMedia media = session == null ? null : session.player.getMedia();
    if (media != null)
      try {
        for (int i = 0; i < media.getTrackCount(); i++) {
          IMedia.Track t = media.getTrack(i);
          if (t == null) continue;
          if (t instanceof IMedia.VideoTrack v)
            details
                .append("\nVideo · ")
                .append(v.codec)
                .append(" · ")
                .append(v.width)
                .append(" × ")
                .append(v.height);
          else if (t instanceof IMedia.AudioTrack a)
            details
                .append("\nAudio · ")
                .append(a.codec)
                .append(" · ")
                .append(a.channels)
                .append(" channels");
        }
      } finally {
        media.release();
      }
    details.append(
        "\n\n"
            + "LibVLC for Android 3.7.8 · VideoLAN\n"
            + "LGPL 2.1 · See the project guide for source and license.");
    new AlertDialog.Builder(this)
        .setTitle("Media info")
        .setMessage(details.toString())
        .setPositiveButton("Done", null)
        .show();
  }

  private void toast(String message) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
  }
}
