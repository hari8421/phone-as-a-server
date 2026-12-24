package dev.homeos;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.util.concurrent.*;

public final class Sharing extends Service {
  private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor();
  private Home home;
  private volatile boolean ended;
  private boolean started, auto;
  private volatile Lan lan;
  private String last = "";
  private NotificationManager manager;
  private final ConnectivityManager.NetworkCallback watch =
      new ConnectivityManager.NetworkCallback() {
        @Override
        public void onLost(Network n) {
          check();
        }

        @Override
        public void onAvailable(Network n) {
          check();
        }

        @Override
        public void onLinkPropertiesChanged(Network n, LinkProperties l) {
          check();
        }

        @Override
        public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) {
          check();
        }
      };

  private void check() {
    if (!ended)
      try {
        io.execute(this::tick);
      } catch (RejectedExecutionException ignored) {
      }
  }

  private Notification notice(String status, boolean warning) {
    PendingIntent open =
        PendingIntent.getActivity(
            this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent stop =
        PendingIntent.getService(
            this,
            1,
            new Intent(this, Sharing.class).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE);
    return new Notification.Builder(this, warning ? "alerts" : "share")
        .setSmallIcon(R.drawable.notification)
        .setContentTitle("HomeOS · " + home.modeName())
        .setContentText(status)
        .setOngoing(true)
        .setContentIntent(open)
        .setOnlyAlertOnce(true)
        .addAction(new Notification.Action.Builder(null, "Stop sharing", stop).build())
        .build();
  }

  private void status(String text, boolean warning) {
    if (text.equals(last) || ended) return;
    last = text;
    home.health.event(text);
    manager.notify(42, notice(text, warning));
    if (warning) manager.notify(43, notice(text, true));
    else manager.cancel(43);
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  @Override
  public void onCreate() {
    super.onCreate();
    home = (Home) getApplication();
    manager = getSystemService(NotificationManager.class);
    manager.createNotificationChannel(
        new NotificationChannel("share", "HomeOS sharing", NotificationManager.IMPORTANCE_LOW));
    manager.createNotificationChannel(
        new NotificationChannel(
            "alerts", "Storage and heat warnings", NotificationManager.IMPORTANCE_DEFAULT));
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int id) {
    if (intent != null && "stop".equals(intent.getAction())) {
      home.stopSharing();
      stopSelf();
      return START_NOT_STICKY;
    }
    if (started) return home.armed() ? START_STICKY : START_NOT_STICKY;
    started = true;
    auto = intent == null || "recover".equals(intent.getAction());
    startForeground(42, notice("Checking connection…", false));
    if (auto && !home.armed()) {
      stopSelf();
      return START_NOT_STICKY;
    }
    try {
      getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(watch);
    } catch (RuntimeException blocked) {
      home.message = "Android could not monitor this network. Try starting again.";
      stopSelf();
      return START_NOT_STICKY;
    }
    home.service = true;
    io.scheduleWithFixedDelay(this::tick, 0, 20, TimeUnit.SECONDS);
    return home.mayRecover() ? START_STICKY : START_NOT_STICKY;
  }

  private void disconnect() {
    Portal p = home.portal;
    lan = null;
    home.portal = null;
    home.health.started = 0;
    home.uploads = false;
    if (p != null) {
      p.close();
      home.pairing.suspend();
    }
  }

  private void waitOrEnd(String reason, boolean warning) {
    disconnect();
    home.message = reason;
    home.starting = false;
    status(reason, warning);
    if (!home.armed()) {
      home.pairing.clear();
      ended = true;
      stopSelf();
    } else auto = true;
  }

  private synchronized void tick() {
    if (ended || home.stopping) return;
    try {
      home.health.sample();
      if (home.health.hot()) {
        waitOrEnd(home.health.alert(), true);
        return;
      }
      if (lan != null && !lan.stillActive(this)) {
        waitOrEnd("Connection changed. Sharing stopped.", false);
        return;
      }
      if (lan == null) {
        Lan route = home.route();
        if (route == null) {
          waitOrEnd(home.routeHelp(), false);
          return;
        }
        if (auto
            && (!home.armed()
                || !home.prefs.getString("armedIP", "").equals(route.address.getHostAddress()))) {
          waitOrEnd("Waiting for the previously approved VPN address.", false);
          return;
        }
        Identity identity = new Identity();
        Portal server =
            new Portal(
                identity.context,
                route.address,
                8443,
                ip ->
                    !home.stopping
                        && route.permits(ip)
                        && route.stillActive(this)
                        && !home.health.hot(),
                home,
                () -> {
                  if (!ended)
                    try {
                      io.execute(
                          () -> {
                            if (!ended) waitOrEnd("Listener closed.", false);
                          });
                    } catch (RejectedExecutionException ignored) {
                    }
                },
                home.pairing);
        if (!route.stillActive(this) || ended) {
          server.close();
          waitOrEnd("Network changed. Check your VPN.", false);
          return;
        }
        synchronized (home) {
          if (home.stopping) {
            server.close();
            return;
          }
          lan = route;
          home.fingerprint = identity.fingerprint;
          home.message = "";
          home.portal = server;
          home.health.started = SystemClock.elapsedRealtime();
          if (!auto) home.pairing.rotate();
          if (!auto && home.mayRecover())
            home.prefs.edit().putString("armedIP", lan.address.getHostAddress()).apply();
          server.start();
          home.starting = false;
        }
      }
      String warning = home.health.alert();
      status(
          warning.isEmpty() ? "Sharing is on. Open to manage access." : warning,
          !warning.isEmpty());
    } catch (Exception error) {
      waitOrEnd(
          "HTTPS unavailable ("
              + error.getClass().getSimpleName()
              + "). Check the network and port 8443.",
          false);
    }
  }

  @Override
  public synchronized void onDestroy() {
    ended = true;
    if (home.service) getSystemService(ConnectivityManager.class).unregisterNetworkCallback(watch);
    Portal p = home.portal;
    home.portal = null;
    home.health.started = 0;
    home.service = false;
    home.starting = false;
    home.uploads = false;
    if (p != null) {
      home.pairing.suspend();
    }
    manager.cancel(43);
    io.shutdownNow();
    if (p != null) new Thread(p::close, "HomeOS-disconnect").start();
    home.health.event("Sharing stopped");
    super.onDestroy();
  }
}
