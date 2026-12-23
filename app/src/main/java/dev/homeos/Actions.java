package dev.homeos;

import static dev.homeos.Library.Failure;
import static java.nio.charset.StandardCharsets.UTF_8;

import android.content.*;
import android.os.PowerManager;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** Only the phone can define destinations. Clients submit IDs and explicit on/off choices. */
final class Actions {
  private final Home home;
  private final SharedPreferences prefs;
  private final AtomicBoolean thinking = new AtomicBoolean();

  Actions(Home home, SharedPreferences prefs) {
    this.home = home;
    this.prefs = prefs;
  }

  private JSONArray devices() throws JSONException {
    return new JSONArray(prefs.getString("devices", "[]"));
  }

  JSONArray labels() throws JSONException {
    JSONArray all = devices(), result = new JSONArray();
    for (int i = 0; i < all.length(); i++) {
      JSONObject d = all.getJSONObject(i);
      result.put(new JSONObject().put("id", d.getString("id")).put("name", d.getString("name")));
    }
    return result;
  }

  private URL endpoint(String url, Lan lan) throws Exception {
    try {
      URI u = new URI(url);
      if (!"http".equals(u.getScheme())
          || u.getUserInfo() != null
          || u.getFragment() != null
          || u.getHost() == null
          || !u.getHost().matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")
          || u.getPort() > 65535
          || u.getPort() == 0
          || url.length() > 1024
          || lan == null) throw new IllegalArgumentException();
      InetAddress addr = InetAddress.getByName(u.getHost());
      if (!addr.getHostAddress().equals(u.getHost())
          || addr.equals(lan.address)
          || !lan.permits(addr)) throw new IllegalArgumentException();
      return u.toURL();
    } catch (Exception e) {
      throw new Failure(
          400, "Use an HTTP address on this Wi-Fi subnet, with a numeric private IPv4 address.");
    }
  }

  synchronized void configure(JSONObject j) throws Exception {
    JSONArray all = devices();
    if (j.has("remove")) {
      for (int i = all.length() - 1; i >= 0; i--)
        if (all.getJSONObject(i).getString("id").equals(j.getString("remove"))) all.remove(i);
    } else {
      String name = j.optString("name").trim();
      if (name.isEmpty() || name.length() > 40 || all.length() >= 16)
        throw new Failure(400, "Use a short name. Maximum 16 devices.");
      for (int i = 0; i < all.length(); i++)
        if (all.getJSONObject(i).getString("name").equalsIgnoreCase(name))
          throw new Failure(409, "Use a unique name.");
      Lan lan = Lan.current(home);
      all.put(
          new JSONObject()
              .put("id", UUID.randomUUID().toString())
              .put("name", name)
              .put("on", endpoint(j.optString("on"), lan).toString())
              .put("off", endpoint(j.optString("off"), lan).toString()));
    }
    prefs.edit().putString("devices", all.toString()).apply();
  }

  synchronized void switchDevice(JSONObject j) throws Exception {
    String mode = j.optString("mode");
    if (!mode.equals("on") && !mode.equals("off")) throw new Failure(400, "Choose on or off.");
    JSONArray all = devices();
    for (int i = 0; i < all.length(); i++) {
      JSONObject d = all.getJSONObject(i);
      if (!d.getString("id").equals(j.optString("id"))) continue;
      Lan lan = Lan.current(home);
      URL url = endpoint(d.getString(mode), lan);
      HttpURLConnection c = (HttpURLConnection) lan.network.openConnection(url, Proxy.NO_PROXY);
      try {
        post(c, "{}", null, 6000);
      } catch (IOException e) {
        throw new Failure(502, "Device did not accept the command. Check its POST URL and Wi-Fi.");
      } finally {
        c.disconnect();
      }
      return;
    }
    throw new Failure(404, "Device unavailable.");
  }

  private void post(HttpURLConnection c, String body, String key, int timeout) throws IOException {
    c.setInstanceFollowRedirects(false);
    c.setConnectTimeout(3500);
    c.setReadTimeout(timeout);
    c.setRequestMethod("POST");
    c.setDoOutput(true);
    c.setRequestProperty("Content-Type", "application/json");
    if (key != null) c.setRequestProperty("Authorization", "Bearer " + key);
    byte[] b = body.getBytes(UTF_8);
    c.setFixedLengthStreamingMode(b.length);
    try (OutputStream out = c.getOutputStream()) {
      out.write(b);
    }
    int status = c.getResponseCode();
    if (status < 200 || status >= 300) throw new IOException();
  }

  String ask(JSONObject j) throws Exception {
    String key = prefs.getString("key", "");
    String prompt = j.optString("prompt").trim();
    if (key.isEmpty())
      throw new Failure(409, "Set up the optional local model on the phone first.");
    if (prompt.isEmpty() || prompt.length() > 1200)
      throw new Failure(400, "Enter a question up to 1,200 characters.");
    if (home.getSystemService(PowerManager.class).getCurrentThermalStatus()
        >= PowerManager.THERMAL_STATUS_SEVERE)
      throw new Failure(503, "Let the phone cool before asking again.");
    if (!thinking.compareAndSet(false, true))
      throw new Failure(409, "The model is busy. Try again shortly.");
    try {
      JSONArray messages =
          new JSONArray()
              .put(
                  new JSONObject()
                      .put("role", "system")
                      .put("content", prefs.getString("persona", Home.DEFAULT_PERSONA)))
              .put(new JSONObject().put("role", "user").put("content", prompt));
      JSONObject req =
          new JSONObject()
              .put("model", "local")
              .put("messages", messages)
              .put("max_tokens", 160)
              .put("stream", false);
      HttpURLConnection c =
          (HttpURLConnection)
              new URL("http://127.0.0.1:8082/v1/chat/completions").openConnection(Proxy.NO_PROXY);
      try {
        post(c, req.toString(), key, 90000);
        try (InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream()) {
          byte[] buffer = new byte[4096];
          int n;
          while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
            if (out.size() > 131072) throw new IOException();
          }
          String answer =
              new JSONObject(out.toString("UTF-8"))
                  .getJSONArray("choices")
                  .getJSONObject(0)
                  .getJSONObject("message")
                  .getString("content");
          return new JSONObject().put("answer", answer).toString();
        }
      } finally {
        c.disconnect();
      }
    } catch (Exception e) {
      throw new Failure(
          502, "Start llama-server in Termux and check the key, port 8082 and model.");
    } finally {
      thinking.set(false);
    }
  }
}
