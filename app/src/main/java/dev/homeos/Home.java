package dev.homeos;

import static dev.homeos.Library.*;

import android.app.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.concurrent.*;
import org.json.*;

public final class Home extends Application implements Portal.Backend {
  static final String DEFAULT_PERSONA =
      "You are a concise home assistant. Answer briefly. You cannot operate devices.";
  final ExecutorService jobs = Executors.newFixedThreadPool(4);
  SharedPreferences prefs;
  Folder folder;
  Actions actions;
  volatile Portal portal;
  volatile boolean starting, uploads;
  volatile String message = "", fingerprint = "";

  @Override
  public void onCreate() {
    super.onCreate();
    prefs = getSharedPreferences("home", MODE_PRIVATE);
    folder = new Folder(this, prefs);
    actions = new Actions(this, prefs);
    jobs.execute(folder::scan);
  }

  @Override
  public Catalog catalog() {
    return folder.index;
  }

  @Override
  public byte[] asset(String path) throws IOException {
    if (!Portal.ASSETS.containsKey(path)) throw new FileNotFoundException();
    try (InputStream in = getAssets().open(path.equals("/") ? "index.html" : path.substring(1))) {
      return in.readAllBytes();
    }
  }

  @Override
  public void upload(String name, long size, InputStream in) throws Exception {
    if (!uploads || portal == null) throw new Failure(403, "Enable uploads on the phone first.");
    folder.upload(name, size, in);
  }

  private synchronized void note(JSONObject j) throws Exception {
    String note = j.getString("text");
    if (note.length() > 6000) throw new Failure(400, "Keep your note under 6,000 characters.");
    long v = prefs.getLong("revision", 0);
    if (j.optLong("revision", -1) != v)
      throw new Failure(409, "Note changed elsewhere. Copy your edits and reload first.");
    prefs.edit().putLong("revision", v + 1).putString("note", note).apply();
  }

  @Override
  public String api(String action, JSONObject j) throws Exception {
    switch (action) {
      case "state":
        return state(false).toString();
      case "library":
        return catalog().json;
      case "scan":
        folder.scan();
        return catalog().json;
      case "note":
        note(j);
        return "{}";
      case "device":
        actions.switchDevice(j);
        return "{}";
      case "ask":
        return actions.ask(j);
      default:
        throw new Failure(404, "Action unavailable.");
    }
  }

  synchronized JSONObject state(boolean local) throws Exception {
    Portal p = portal;
    Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    int battery =
        getSystemService(BatteryManager.class)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    int temp = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
    File data = Environment.getDataDirectory();
    JSONObject state =
        new JSONObject()
            .put("name", Build.MODEL)
            .put("folder", folder.name)
            .put("catalog", System.identityHashCode(folder.index))
            .put("online", p != null)
            .put("starting", starting)
            .put("uploads", uploads)
            .put("scanning", folder.scanning)
            .put("warning", folder.warning)
            .put("free", data.getUsableSpace())
            .put("total", data.getTotalSpace())
            .put("battery", battery)
            .put("temperature", temp / 10.0)
            .put("devices", actions.labels())
            .put("ai", !prefs.getString("key", "").isEmpty())
            .put("note", prefs.getString("note", ""))
            .put("revision", prefs.getLong("revision", 0))
            .put("sessions", p == null ? 0 : p.pairing.count());
    if (local) {
      state
          .put("address", p == null ? "" : "https://" + p.authority)
          .put("fingerprint", fingerprint)
          .put("code", p == null ? "" : p.pairing.code())
          .put("seconds", p == null ? 0 : p.pairing.seconds())
          .put("message", message)
          .put("persona", prefs.getString("persona", DEFAULT_PERSONA));
    }
    return state;
  }
}
