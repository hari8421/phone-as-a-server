package dev.homeos;

import android.content.*;

public final class Recover extends BroadcastReceiver {
  @Override
  public void onReceive(Context context, Intent intent) {
    if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
    Home home = (Home) context.getApplicationContext();
    if (!home.armed()) return;
    try {
      context.startForegroundService(new Intent(context, Sharing.class).setAction("recover"));
    } catch (RuntimeException unavailable) {
      home.message = "Android blocked automatic recovery. Start sharing manually.";
    }
  }
}
