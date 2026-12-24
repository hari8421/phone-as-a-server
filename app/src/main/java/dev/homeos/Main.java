package dev.homeos;

import static dev.homeos.Library.*;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.os.*;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.webkit.*;
import android.widget.FrameLayout;
import java.io.*;
import java.util.*;
import org.json.*;

public final class Main extends Activity {
  private static final String ORIGIN = "https://appassets.androidplatform.net";
  private static final int SOURCE = 23, PICK = 20, VOICE = 21, NOTICE = 22;
  private Home home;
  private WebView view;
  private FrameLayout content;
  private View fullscreen;
  private WebChromeClient.CustomViewCallback onFullscreenClosed;
  private TextToSpeech speech;
  private boolean ready;
  private volatile boolean picking;

  @Override
  protected void onCreate(Bundle saved) {
    super.onCreate(saved);
    home = (Home) getApplication();
    getWindow()
        .setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
    getWindow().setDecorFitsSystemWindows(false);
    view = new WebView(this);
    content = new FrameLayout(this);
    content.addView(view);
    content.setOnApplyWindowInsetsListener(
        (v, w) -> {
          Insets i =
              w.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.displayCutout()
                      | WindowInsets.Type.ime());
          v.setPadding(i.left, i.top, i.right, i.bottom);
          return WindowInsets.CONSUMED;
        });
    WebSettings s = view.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setAllowFileAccess(false);
    s.setAllowContentAccess(false);
    s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    s.setMediaPlaybackRequiresUserGesture(false);
    view.setWebViewClient(new LocalOnly());
    view.setWebChromeClient(
        new WebChromeClient() {
          @Override
          public void onShowCustomView(View video, CustomViewCallback callback) {
            if (fullscreen != null) {
              callback.onCustomViewHidden();
              return;
            }
            fullscreen = video;
            onFullscreenClosed = callback;
            content.addView(video, new FrameLayout.LayoutParams(-1, -1));
            getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
          }

          @Override
          public void onHideCustomView() {
            leaveFullscreen();
          }
        });
    view.addJavascriptInterface(new Bridge(), "Phone");
    setContentView(content);
    getOnBackInvokedDispatcher()
        .registerOnBackInvokedCallback(
            0,
            () -> {
              if (fullscreen != null) {
                leaveFullscreen();
                return;
              }
              view.evaluateJavascript(
                  "window.goBack ? window.goBack() : false",
                  v -> {
                    if (!"true".equals(v)) moveTaskToBack(true);
                  });
            });
    view.loadUrl(ORIGIN + "/");
  }

  private void leaveFullscreen() {
    if (fullscreen == null) return;
    content.removeView(fullscreen);
    fullscreen = null;
    getWindow().getInsetsController().show(WindowInsets.Type.systemBars());
    WebChromeClient.CustomViewCallback cb = onFullscreenClosed;
    onFullscreenClosed = null;
    cb.onCustomViewHidden();
  }

  /** No remote documents, HTML uploads, subframes or navigations get the phone bridge. */
  private final class LocalOnly extends WebViewClient {
    @Override
    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
      return true;
    }

    @Override
    public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
      String url = req.getUrl().toString();
      if (url.startsWith(ORIGIN + "/") && "GET".equals(req.getMethod())) {
        String path = url.substring(ORIGIN.length());
        try {
          if (Portal.ASSETS.containsKey(path)) {
            Map<String, String> headers =
                Map.of(
                    "Content-Security-Policy",
                    Portal.POLICY.replace("frame-src 'self'", "frame-src 'none'"),
                    "X-Content-Type-Options",
                    "nosniff",
                    "Cache-Control",
                    "no-store");
            return new WebResourceResponse(
                Portal.ASSETS.get(path),
                "UTF-8",
                200,
                "OK",
                headers,
                new ByteArrayInputStream(home.asset(path)));
          }
          if (path.startsWith("/file/") && !req.isForMainFrame()) {
            Item item = home.catalog().get(path.substring(6));
            if (!Set.of("movies", "music", "images").contains(item.kind)
                && !"text/vtt".equals(item.type)) throw new IOException();
            String range = null;
            for (Map.Entry<String, String> h : req.getRequestHeaders().entrySet())
              if ("Range".equalsIgnoreCase(h.getKey())) range = h.getValue();
            Slice slice = new Slice(item.size, range);
            Map<String, String> headers = new HashMap<>();
            headers.put("Accept-Ranges", "bytes");
            headers.put("Content-Length", "" + slice.length);
            headers.put("Cache-Control", "no-store");
            headers.put("X-Content-Type-Options", "nosniff");
            if (slice.partial) headers.put("Content-Range", slice.contentRange());
            return new WebResourceResponse(
                item.type,
                null,
                slice.partial ? 206 : 200,
                slice.partial ? "Partial Content" : "OK",
                headers,
                bounded(item.source.open(slice.start), slice.length));
          }
        } catch (Exception ignored) {
        }
      }
      return new WebResourceResponse(
          "text/plain",
          "UTF-8",
          404,
          "Unavailable",
          Map.of(),
          new ByteArrayInputStream(new byte[0]));
    }
  }

  private void js(String code) {
    runOnUiThread(
        () -> {
          if (!isDestroyed() && !isFinishing()) view.evaluateJavascript(code, null);
        });
  }

  private void warn(String message) {
    js("window.notice?.(" + JSONObject.quote(message) + ")");
  }

  private final class Bridge {
    @JavascriptInterface
    public void request(int id, String op, String data) {
      if (data == null || data.length() > 32768) return;
      home.jobs.execute(
          () -> {
            try {
              String result = local(op, new JSONObject(data));
              js("window.receive?.(" + id + ",null," + JSONObject.quote(result) + ")");
            } catch (Exception e) {
              String error =
                  e instanceof Failure
                      ? e.getMessage()
                      : "Unable to complete that action. Check the phone settings.";
              js("window.receive?.(" + id + "," + JSONObject.quote(error) + ")");
            }
          });
    }
  }

  private String local(String op, JSONObject args) throws Exception {
    switch (op) {
      case "state":
        return home.state(true).toString();
      case "start":
        synchronized (home) {
          if (home.service || home.portal != null || home.starting || picking)
            throw new Failure(409, "Wait for the current operation.");
          home.stopping = false;
          home.disarm();
          home.starting = true;
          home.message = "";
        }
        runOnUiThread(
            () -> {
              try {
                startForegroundService(new Intent(this, Sharing.class));
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED)
                  requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTICE);
              } catch (Exception e) {
                home.starting = false;
                home.message = "Start sharing with the app in the foreground.";
              }
            });
        break;
      case "stop":
        home.stopSharing();
        stopService(new Intent(this, Sharing.class));
        break;
      case "rotate":
        Portal p = home.portal;
        if (p == null) throw new Failure(400, "Start sharing first.");
        p.pairing.rotate(args.optString("id", "guest"), args.optBoolean("trust"));
        home.health.event("Pairing code issued");
        break;
      case "uploads":
        home.uploads = home.portal != null && home.folder.tree != null && args.optBoolean("value");
        break;
      case "pick":
      case "forget":
        synchronized (home) {
          if (home.service || home.portal != null || home.starting || picking)
            throw new Failure(409, "Stop sharing before changing folders.");
          picking = true;
        }
        if (op.equals("forget")) {
          try {
            home.disarm();
            home.folder.select(null, 0);
          } finally {
            picking = false;
          }
        } else
          runOnUiThread(
              () -> {
                try {
                  startActivityForResult(
                      new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                          .addFlags(
                              Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                  | Intent.FLAG_GRANT_READ_URI_PERMISSION
                                  | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                  | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),
                      PICK);
                } catch (Exception e) {
                  picking = false;
                  warn("Install or enable the system file picker.");
                }
              });
        break;
      case "network":
        return home.network(args);
      case "vpnSettings":
        runOnUiThread(
            () -> {
              try {
                String pkg =
                    home.mode().equals(Route.TAIL) ? "com.tailscale.ipn" : "com.wireguard.android";
                Intent start =
                    args.optBoolean("settings")
                        ? null
                        : getPackageManager().getLaunchIntentForPackage(pkg);
                startActivity(
                    start != null
                        ? start
                        : new Intent(android.provider.Settings.ACTION_VPN_SETTINGS));
              } catch (Exception e) {
                warn("Open Android Settings → Network & internet → VPN.");
              }
            });
        break;
      case "addProfile":
        home.pairing.add(args.optString("name"), args.optString("role"));
        home.health.event("Profile created");
        break;
      case "removeProfile":
      case "revoke":
        {
          boolean remove = op.equals("removeProfile");
          String id = args.getString("id");
          if (remove) home.pairing.remove(id);
          else home.pairing.revokeId(id);
          Portal live = home.portal;
          if (live != null) live.cut(id, remove);
          home.health.event(remove ? "Profile removed" : "Session revoked");
          break;
        }
      case "revokeLinks":
        {
          home.pairing.clearLinks();
          Portal live = home.portal;
          if (live != null) live.cutLinks();
          home.health.event("File links revoked");
          break;
        }
      case "qr":
        {
          Portal live = home.portal;
          if (live == null) throw new Failure(409, "Start sharing to generate a QR code.");
          String address = "https://" + live.authority;
          if (args.has("id")) {
            address += "/s/" + live.pairing.link(home.catalog().get(args.getString("id")));
            home.health.event("10-minute file link issued");
          }
          return new JSONObject().put("url", address).put("image", Qr.image(address)).toString();
        }
      case "copyLink":
        {
          Portal live = home.portal;
          String link = args.getString("url");
          if (live != null && link.startsWith("https://" + live.authority))
            runOnUiThread(
                () -> {
                  ClipData data = ClipData.newPlainText("HomeOS", link);
                  PersistableBundle extras = new PersistableBundle();
                  extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                  data.getDescription().setExtras(extras);
                  getSystemService(ClipboardManager.class).setPrimaryClip(data);
                });
          break;
        }
      case "manager":
        return home.folder.manager().toString();
      case "manage":
        home.folder.manage(args);
        home.pairing.clearLinks();
        Portal online = home.portal;
        if (online != null) online.cutLinks();
        home.health.event("File manager · " + args.optString("op"));
        break;
      case "pickBackup":
        runOnUiThread(
            () -> {
              try {
                startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                | Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),
                    SOURCE);
              } catch (Exception unavailable) {
                warn("Open the Android system file picker.");
              }
            });
        break;
      case "discoverBackup":
      case "pairBackup":
      case "autoBackup":
      case "cancelBackup":
      case "forgetBackup":
      case "runBackup":
        return home.backup.setup(op, args);
      case "configure":
        home.actions.configure(args);
        break;
      case "model":
        String key = args.optString("key").trim();
        if (!key.isEmpty() && !key.matches("[a-zA-Z0-9_-]{16,128}"))
          throw new Failure(400, "Use 16–128 letters, numbers, hyphens or underscores.");
        String persona = args.optString("persona").trim();
        if (persona.length() > 600) throw new Failure(400, "Use a shorter instruction.");
        home.prefs
            .edit()
            .putString("key", key)
            .putString("persona", persona.isEmpty() ? Home.DEFAULT_PERSONA : persona)
            .apply();
        break;
      case "listen":
        runOnUiThread(
            () -> {
              try {
                startActivityForResult(
                    new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true),
                    VOICE);
              } catch (Exception e) {
                warn("No speech recognizer. Type a command instead.");
              }
            });
        break;
      case "speak":
        String text = args.optString("text");
        runOnUiThread(() -> speak(text));
        break;
      default:
        return home.api(op, args);
    }
    return "{}";
  }

  private void speak(String words) {
    if (speech == null) {
      speech =
          new TextToSpeech(
              this,
              status -> {
                ready = status == TextToSpeech.SUCCESS;
                if (ready) speak(words);
                else warn("Speech output unavailable.");
              });
    } else if (ready) speech.speak(words, TextToSpeech.QUEUE_FLUSH, null, "home");
  }

  @Override
  protected void onActivityResult(int req, int result, Intent data) {
    super.onActivityResult(req, result, data);
    if (req == SOURCE && result == RESULT_OK && data != null && data.getData() != null) {
      home.jobs.execute(
          () -> {
            try {
              home.backup.pick(data.getData());
              js("window.refresh?.()");
            } catch (Exception e) {
              warn(
                  e instanceof Failure
                      ? e.getMessage()
                      : "Cannot read this folder. Choose a local photo folder.");
            }
          });
    } else if (req == PICK) {
      if (result != RESULT_OK || data == null || data.getData() == null) {
        picking = false;
        return;
      }
      picking = true;
      home.jobs.execute(
          () -> {
            try {
              home.disarm();
              if (home.backup.overlapsSource(data.getData()))
                throw new Failure(400, "Choose a folder separate from your backup source.");
              home.folder.select(
                  data.getData(),
                  data.getFlags()
                      & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                          | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
            } catch (Exception e) {
              warn(
                  e instanceof Failure
                      ? e.getMessage()
                      : "Could not save access. Choose a folder in internal storage.");
            } finally {
              picking = false;
              js("window.refresh?.(true)");
            }
          });
    } else if (req == VOICE && result == RESULT_OK && data != null) {
      ArrayList<String> words = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
      if (words != null && !words.isEmpty())
        js("window.heard?.(" + JSONObject.quote(words.get(0)) + ")");
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    js("window.refresh?.(true)");
  }

  @Override
  protected void onDestroy() {
    leaveFullscreen();
    if (speech != null) speech.shutdown();
    view.removeJavascriptInterface("Phone");
    view.destroy();
    super.onDestroy();
  }
}
