package dev.homeos;

import android.app.ActivityManager;
import android.content.*;
import android.net.TrafficStats;
import android.os.*;
import java.util.*;
import org.json.*;

final class Health {
  private final Home home;
  private final ArrayDeque<String> events = new ArrayDeque<>();
  private final Deque<Double> history = new ArrayDeque<>();
  private long previous, cpu, sampleAt;
  private double use;
  volatile long started;

  Health(Home home) {
    this.home = home;
  }

  private static long time() {
    return SystemClock.elapsedRealtime();
  }

  synchronized void event(String message) {
    events.addFirst(
        android.text.format.DateFormat.format("HH:mm", System.currentTimeMillis())
            + "  "
            + message);
    while (events.size() > 15) events.removeLast();
  }

  int thermal() {
    return home.getSystemService(PowerManager.class).getCurrentThermalStatus();
  }

  boolean hot() {
    return thermal() >= PowerManager.THERMAL_STATUS_SEVERE;
  }

  long free() {
    return Environment.getDataDirectory().getUsableSpace();
  }

  String alert() {
    if (hot()) return "Android reports severe heat. Sharing and backups paused.";
    if (free() < 1024L * 1024 * 1024) return "Less than 1 GiB of internal storage remains.";
    return "";
  }

  synchronized void sample() {
    long now = time();
    if (previous > 0 && now - previous < 2000) return;
    long used = android.os.Process.getElapsedCpuTime();
    if (previous > 0)
      use =
          Math.round(
                  1000.0
                      * Math.max(0, used - cpu)
                      / (now - previous)
                      / Runtime.getRuntime().availableProcessors())
              / 10.0;
    previous = now;
    cpu = used;
    if (sampleAt == 0 || now - sampleAt >= 59000) {
      Intent b = home.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
      if (b != null && b.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) {
        history.addLast(b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        while (history.size() > 60) history.removeFirst();
      }
      sampleAt = now;
    }
  }

  synchronized JSONObject json() throws Exception {
    sample();
    ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
    home.getSystemService(ActivityManager.class).getMemoryInfo(mem);
    int uid = android.os.Process.myUid();
    Portal p = home.portal;
    return new JSONObject()
        .put("uptime", started == 0 ? 0 : (time() - started) / 1000)
        .put("cpu", use)
        .put("ram", mem.availMem)
        .put("ramTotal", mem.totalMem)
        .put("tx", TrafficStats.getUidTxBytes(uid))
        .put("rx", TrafficStats.getUidRxBytes(uid))
        .put("thermal", thermal())
        .put("alert", alert())
        .put("history", new JSONArray(history))
        .put("connections", p == null ? 0 : p.connections())
        .put("events", new JSONArray(events));
  }
}
