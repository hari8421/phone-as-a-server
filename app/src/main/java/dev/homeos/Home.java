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
  Health health;
  Artwork artwork;
  Pairing pairing;
  Backup backup;
  volatile boolean service, stopping;

  String mode() {
    return prefs.getString("mode", Route.WIFI);
  }

  String modeName() {
    return switch (mode()) {
      case "tail" -> "Tailscale VPN";
      case "vpn" -> "Private VPN";
      default -> "Wi-Fi";
    };
  }

  Lan route() {
    return Lan.current(this, mode(), prefs.getString("peer", ""));
  }

  boolean mayRecover() {
    return !mode().equals(Route.WIFI) && prefs.getBoolean("recover", false);
  }

  boolean armed() {
    return mayRecover() && !prefs.getString("armedIP", "").isEmpty();
  }

  synchronized void stopSharing() {
    stopping = true;
    disarm();
    message = "";
  }

  void disarm() {
    prefs.edit().remove("armedIP").apply();
    pairing.clear();
    uploads = false;
  }

  String routeHelp() {
    return switch (mode()) {
      case "tail" -> "Connect Tailscale on the server phone. Waiting for its VPN address.";
      case "vpn" -> "Connect an Android VPN with a private IPv4 address.";
      default -> "Use trusted private IPv4 Wi-Fi. Select VPN mode for remote access.";
    };
  }

  synchronized String network(JSONObject j) throws Exception {
    if (service || starting || portal != null)
      throw new Failure(409, "Stop sharing before changing network mode.");
    String peer = j.optString("peer").trim();
    String selected = Route.validate(j.optString("mode"), peer);
    disarm();
    prefs
        .edit()
        .putString("mode", selected)
        .putString("peer", peer)
        .putBoolean("recover", !selected.equals(Route.WIFI) && j.optBoolean("recover"))
        .apply();
    message = "";
    health.event("Network set to " + modeName());
    return "{}";
  }

  volatile Portal portal;
  volatile boolean starting, uploads;
  volatile String message = "", fingerprint = "";

  @Override
  public void onCreate() {
    super.onCreate();
    if (!getPackageName().equals(getProcessName())) return;
    prefs = getSharedPreferences("home", MODE_PRIVATE);
    health = new Health(this);
    pairing =
        new Pairing(
            SystemClock::elapsedRealtime,
            System::currentTimeMillis,
            new Pairing.Store() {
              public String read() {
                return prefs.getString("grants", "{}");
              }

              public void write(String s) {
                prefs.edit().putString("grants", s).apply();
              }
            });
    if (!armed()) pairing.clear();
    backup = new Backup(this);
    folder = new Folder(this, prefs);
    artwork = new Artwork(this);
    actions = new Actions(this, prefs);
    jobs.execute(folder::scan);
  }

  @Override
  public byte[] artwork(Item item, boolean large) throws Exception {
    return artwork.get(item, large);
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
  public void upload(Pairing.Profile profile, String name, long size, InputStream in)
      throws Exception {
    if (health.hot()) throw new Failure(503, "Let the server cool first.");
    if ((!uploads && !profile.backup()) || portal == null)
      throw new Failure(403, "Enable uploads on the phone first.");
    folder.upload(name, size, in, profile);
    health.event(profile.name + (profile.backup() ? " backed up a photo" : " uploaded a file"));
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
        if (!mode().equals(Route.WIFI))
          throw new Failure(403, "Device controls require Wi-Fi mode.");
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
            .put("previews", true)
            .put("online", p != null)
            .put("modeName", modeName())
            .put("service", service)
            .put("starting", starting)
            .put("uploads", uploads)
            .put("scanning", folder.scanning)
            .put("warning", folder.warning)
            .put("free", data.getUsableSpace())
            .put("total", data.getTotalSpace())
            .put("battery", battery)
            .put("temperature", temp / 10.0)
            .put("devices", local || mode().equals(Route.WIFI) ? actions.labels() : new JSONArray())
            .put("ai", !prefs.getString("key", "").isEmpty())
            .put("note", prefs.getString("note", ""))
            .put("revision", prefs.getLong("revision", 0))
            .put("sessions", p == null ? 0 : p.pairing.count());
    if (local) {
      JSONObject access = pairing.describe();
      JSONArray people = access.getJSONArray("people");
      Catalog library = catalog();
      for (int i = 0; i < people.length(); i++) {
        JSONObject item = people.getJSONObject(i);
        String root = item.optString("root");
        if (!root.isEmpty()) item.put("bytes", library.personalBytes.getOrDefault(root, 0L));
      }
      state
          .put("nativeMovies", true)
          .put("address", p == null ? "" : "https://" + p.authority)
          .put("fingerprint", fingerprint)
          .put("code", p == null ? "" : p.pairing.code())
          .put("seconds", p == null ? 0 : p.pairing.seconds())
          .put("message", message)
          .put("persona", prefs.getString("persona", DEFAULT_PERSONA))
          .put("mode", mode())
          .put("peer", prefs.getString("peer", ""))
          .put("recover", mayRecover())
          .put("access", access)
          .put("health", health.json())
          .put("client", backup.state());
      Lan route = route();
      state.put(
          "network",
          route == null ? routeHelp() : modeName() + " · " + route.address.getHostAddress());
    }
    return state;
  }
}
