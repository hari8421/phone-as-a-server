package dev.homeos;

import static dev.homeos.Library.Failure;

import android.app.job.*;
import android.content.*;
import android.database.Cursor;
import android.net.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLException;
import org.json.*;

/**
 * Optional sender. A tree grant replaces system-wide gallery access. No source is ever modified.
 */
final class Backup {
  private static final int PERIODIC = 1903;
  private final Home home;
  private final SharedPreferences prefs, done;
  private final AtomicBoolean running = new AtomicBoolean();
  private volatile BackupTransport transport;
  private volatile String progress = "";
  private volatile boolean cancelled;

  Backup(Home home) {
    this.home = home;
    prefs = home.getSharedPreferences("backup", Context.MODE_PRIVATE);
    done = home.getSharedPreferences("backed-up", Context.MODE_PRIVATE);
  }

  JSONObject state() throws Exception {
    return new JSONObject()
        .put("source", prefs.getString("source", ""))
        .put("address", prefs.getString("ip", ""))
        .put("until", prefs.getLong("until", 0))
        .put("auto", prefs.getBoolean("auto", false))
        .put("running", running.get())
        .put("last", prefs.getLong("last", 0))
        .put("status", progress.isEmpty() ? prefs.getString("status", "") : progress);
  }

  synchronized void pick(Uri uri) throws Exception {
    idle();
    if (overlaps(uri, home.folder.tree)) throw new Failure(400, "Choose a separate camera folder.");
    home.getContentResolver()
        .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    String old = prefs.getString("tree", "");
    prefs
        .edit()
        .putString("tree", uri.toString())
        .putString("source", DocumentsContract.getTreeDocumentId(uri).replaceFirst("^.*[:/]", ""))
        .apply();
    if (!old.isEmpty() && !old.equals(uri.toString())) release(old);
  }

  boolean overlapsSource(Uri shared) {
    String source = prefs.getString("tree", "");
    return !source.isEmpty() && overlaps(shared, Uri.parse(source));
  }

  private static boolean overlaps(Uri a, Uri b) {
    if (a == null || b == null || !a.getAuthority().equals(b.getAuthority())) return false;
    String first = DocumentsContract.getTreeDocumentId(a) + "/",
        second = DocumentsContract.getTreeDocumentId(b) + "/";
    return first.startsWith(second) || second.startsWith(first);
  }

  private void release(String old) {
    if (old.isEmpty() || Uri.parse(old).equals(home.folder.tree)) return;
    try {
      home.getContentResolver()
          .releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION);
    } catch (Exception ignored) {
    }
  }

  private void idle() throws Failure {
    if (running.get()) throw new Failure(409, "Stop the active backup first.");
  }

  private static String error(Exception e) {
    if (e instanceof Failure) return e.getMessage();
    if (e instanceof SSLException)
      return "Certificate changed or TLS failed. Verify the fingerprint again.";
    if (e instanceof SecurityException) return "Reselect your camera folder.";
    return "Check the server address, VPN, folder access and network.";
  }

  synchronized String setup(String action, JSONObject j) throws Exception {
    if (action.equals("cancelBackup")) {
      cancel();
      return "{}";
    }
    idle();
    switch (action) {
      case "discoverBackup", "pairBackup" -> {
        String ip = BackupTransport.parse(j.optString("address"));
        if (!reachable(ip))
          throw new Failure(400, "Use the same private Wi-Fi or connect your VPN before pairing.");
        try {
          if (action.equals("discoverBackup"))
            return new JSONObject().put("pin", new BackupTransport(ip, null).discover()).toString();
          String pin = j.getString("pin");
          JSONObject auth = new BackupTransport(ip, pin).pair(j.getString("code"));
          schedule(false);
          prefs
              .edit()
              .putString("token", auth.getString("token"))
              .putString("ip", ip)
              .putString("pin", pin)
              .putLong("until", auth.getLong("until"))
              .putString("profile", auth.getString("profile"))
              .putString("status", "Paired for uploads only.")
              .apply();
        } catch (Exception e) {
          throw new Failure(400, error(e));
        }
      }
      case "autoBackup" -> schedule(j.optBoolean("value"));
      case "forgetBackup" -> {
        schedule(false);
        release(prefs.getString("tree", ""));
        prefs.edit().clear().apply();
        done.edit().clear().apply();
        progress = "";
      }
      case "runBackup" -> {
        ready();
        if (running.compareAndSet(false, true)) {
          cancelled = false;
          home.jobs.execute(this::transfer);
        }
      }
      default -> throw new Failure(400, "Unknown backup option.");
    }
    return "{}";
  }

  private void ready() throws Failure {
    if (prefs.getLong("until", 0) <= System.currentTimeMillis())
      throw new Failure(401, "Pair this phone for backup first.");
    if (!prefs.contains("tree")) throw new Failure(400, "Pick a photo folder first.");
  }

  private void schedule(boolean enable) throws Exception {
    JobScheduler jobs = home.getSystemService(JobScheduler.class);
    if (enable) {
      ready();
      JobInfo job =
          new JobInfo.Builder(PERIODIC, new ComponentName(home, BackupJob.class))
              .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
              .setRequiresBatteryNotLow(true)
              .setPersisted(true)
              .setPeriodic(6 * 3600_000L)
              .build();
      if (jobs.schedule(job) != JobScheduler.RESULT_SUCCESS)
        throw new Failure(409, "Android could not schedule this backup.");
    } else jobs.cancel(PERIODIC);
    prefs.edit().putBoolean("auto", enable).apply();
  }

  boolean startScheduled(Runnable finish) {
    synchronized (this) {
      if (!prefs.getBoolean("auto", false) || !running.compareAndSet(false, true)) return false;
      cancelled = false;
    }
    home.jobs.execute(
        () -> {
          try {
            transfer();
          } finally {
            finish.run();
          }
        });
    return true;
  }

  void cancel() {
    cancelled = true;
    BackupTransport client = transport;
    if (client != null) client.cancel();
  }

  private boolean reachable(String ip) {
    java.net.InetAddress address = Route.numeric(ip);
    if (address == null) return false;
    Lan onWifi = Lan.current(home);
    if (onWifi != null) return onWifi.permits(address) && !onWifi.address.equals(address);
    Lan vpn = Lan.current(home, Route.tail(address) ? Route.TAIL : Route.VPN, ip);
    return vpn != null && vpn.permits(address) && !vpn.address.equals(address);
  }

  private void transfer() {
    int copied = 0, skipped = 0;
    String result = "Backup stopped.";
    try {
      ready();
      String ip = prefs.getString("ip", ""),
          cert = prefs.getString("pin", ""),
          profile = prefs.getString("profile", "");
      if (!reachable(ip)) throw new Failure(503, "Waiting for server Wi-Fi or VPN.");
      transport = new BackupTransport(ip, cert);
      Uri source = Uri.parse(prefs.getString("tree", ""));
      Uri children =
          DocumentsContract.buildChildDocumentsUriUsingTree(
              source, DocumentsContract.getTreeDocumentId(source));
      ContentResolver cr = home.getContentResolver();
      String[] fields = {
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED
      };
      progress = "Checking for new photos…";
      try (Cursor c = cr.query(children, fields, null, null, null)) {
        if (c == null) throw new IOException();
        while (c.moveToNext()) {
          if (cancelled) throw new InterruptedIOException();
          String name = c.getString(1);
          long size = c.getLong(2);
          if (name == null || !Names.photo(name) || name.startsWith(".")) continue;
          if (size <= 0 || size > 512L * 1024 * 1024) {
            skipped++;
            continue;
          }
          String marker =
              Pairing.digest(
                  cert
                      + "|"
                      + profile
                      + "|"
                      + source
                      + "|"
                      + c.getString(0)
                      + "|"
                      + size
                      + "|"
                      + c.getLong(3));
          if (done.getBoolean(marker, false)) continue;
          if (home.health.hot()) throw new Failure(503, "Phone is hot. Retry later.");
          if (!reachable(ip)) throw new Failure(503, "Network changed. Retry later.");
          String safe = name.replaceAll("[^a-zA-Z0-9._-]", "_");
          if (safe.length() > 120) safe = safe.substring(safe.length() - 120);
          String remote = "Photo-" + marker.substring(0, 16) + "-" + safe;
          Uri file = DocumentsContract.buildDocumentUriUsingTree(source, c.getString(0));
          progress = "Copying photo " + (copied + 1) + "…";
          try (InputStream in = cr.openInputStream(file)) {
            if (in == null) throw new IOException();
            transport.post(prefs.getString("token", ""), remote, size, in);
          }
          done.edit().putBoolean(marker, true).apply();
          copied++;
        }
      }
      result =
          copied
              + " new photos copied."
              + (skipped == 0 ? "" : " " + skipped + " files skipped due to size.");
    } catch (Exception e) {
      result = copied + " copied. " + (cancelled ? "Canceled." : error(e));
    } finally {
      prefs.edit().putString("status", result).putLong("last", System.currentTimeMillis()).apply();
      home.health.event(result);
      transport = null;
      progress = "";
      running.set(false);
    }
  }
}
