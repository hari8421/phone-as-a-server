package dev.homeos;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.util.concurrent.*;

public final class Sharing extends Service {
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private Home home;
  private volatile boolean ended;
  private boolean started;
  private volatile Lan lan;
  private final ConnectivityManager.NetworkCallback watch =
      new ConnectivityManager.NetworkCallback() {
        @Override
        public void onLost(Network n) {
          if (lan != null && lan.network.equals(n)) lost();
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
        public void onCapabilitiesChanged(Network n, NetworkCapabilities c) {
          check();
        }

        private void check() {
          Lan current = lan;
          if (current != null && !current.matches(Lan.current(Sharing.this))) lost();
        }
      };

  private void lost() {
    end("Network changed. Start sharing again on trusted Wi-Fi.");
  }

  private void end(String reason) {
    if (ended) return;
    home.message = reason;
    stopSelf();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  @Override
  public void onCreate() {
    super.onCreate();
    home = (Home) getApplication();
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int id) {
    if (intent != null && "stop".equals(intent.getAction())) {
      stopSelf();
      return START_NOT_STICKY;
    }
    if (started) return START_NOT_STICKY;
    started = true;
    NotificationManager manager = getSystemService(NotificationManager.class);
    manager.createNotificationChannel(
        new NotificationChannel("share", "Wi-Fi sharing", NotificationManager.IMPORTANCE_LOW));
    PendingIntent open =
        PendingIntent.getActivity(
            this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent stop =
        PendingIntent.getService(
            this,
            1,
            new Intent(this, Sharing.class).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE);
    Notification notice =
        new Notification.Builder(this, "share")
            .setSmallIcon(R.drawable.notification)
            .setContentTitle("HomeOS is sharing over Wi-Fi")
            .setContentText("Open to pair a browser or check access.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(new Notification.Action.Builder(null, "Stop sharing", stop).build())
            .build();
    startForeground(42, notice);
    getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(watch);
    io.execute(
        () -> {
          try {
            lan = Lan.current(this);
            if (lan == null) {
              end("Connect to private IPv4 Wi-Fi and pause any VPN before starting.");
              return;
            }
            Identity identity = new Identity();
            Lan initial = lan;
            Portal server =
                new Portal(
                    identity.context,
                    initial.address,
                    8443,
                    ip -> initial.permits(ip) && initial.matches(Lan.current(this)),
                    home,
                    this::lost,
                    new Pairing(SystemClock::elapsedRealtime));
            synchronized (Sharing.this) {
              if (ended || !initial.matches(Lan.current(this))) {
                server.close();
                lost();
                return;
              }
              home.fingerprint = identity.fingerprint;
              home.portal = server;
              server.start();
            }
          } catch (Exception e) {
            end(
                "Could not start HTTPS ("
                    + e.getClass().getSimpleName()
                    + "). Check Wi-Fi and port 8443.");
          } finally {
            home.starting = false;
          }
        });
    return START_NOT_STICKY;
  }

  @Override
  public synchronized void onDestroy() {
    ended = true;
    if (started) getSystemService(ConnectivityManager.class).unregisterNetworkCallback(watch);
    Portal p = home.portal;
    home.portal = null;
    home.starting = false;
    home.uploads = false;
    if (p != null) {
      p.pairing.clear();
      io.execute(p::close);
    }
    io.shutdown();
    super.onDestroy();
  }
}
