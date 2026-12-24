package dev.homeos;

import static dev.homeos.Library.*;

import java.io.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLException;
import org.json.JSONObject;

final class AccessChecks {
  static void require(boolean ok) {
    if (!ok) throw new AssertionError();
  }

  static void run() throws Exception {
    Item feature = new Item("1", "Movie.MKV", "Trip/", 5000000, 0, null);
    Item alt = new Item("2", "Movie.srt", "Trip/", 600, 0, null);
    Item sibling = new Item("3", "Movie.vtt", "Other/", 500, 0, null);
    Item track = new Item("4", "movie.VTT", "Trip/", 900, 0, null);
    Item huge = new Item("5", "Movie.vtt", "Trip/", 3100000, 0, null);
    Catalog gallery = new Catalog(List.of(feature, alt, sibling, huge));
    require(Playback.movie(gallery, "1") == feature);
    require(Playback.caption(gallery, feature) == alt);
    require(Playback.caption(new Catalog(List.of(alt, track)), feature) == track);
    require(Playback.caption(new Catalog(List.of(huge, sibling)), feature) == null);
    require(Playback.time(7234000).equals("2:00:34") && Playback.time(340000).equals("5:40"));
    require(Playback.seek(-5, 60000) == 0 && Playback.seek(90000, 60000) == 59999);
    require(Playback.resume(59000, 60000) == 0 && Playback.resume(52500, 60000) == 52500);
    require(
        Playback.hasPreview(feature, false)
            && !Playback.hasPreview(feature, true)
            && !Playback.hasPreview(alt, false));
    try {
      Playback.movie(gallery, "2");
      throw new AssertionError("Non-movie accepted");
    } catch (Failure e) {
      require(e.status == 400);
    }
    byte[] original = new byte[65003];
    original[63002] = 7;
    require(
        sameContent(
            new ByteArrayInputStream(original),
            new ByteArrayInputStream(original),
            original.length));
    require(
        !sameContent(
            new ByteArrayInputStream(original),
            new ByteArrayInputStream(new byte[65003]),
            original.length));
    require(
        !sameContent(new ByteArrayInputStream(original), new ByteArrayInputStream(original), 555));
    require(
        !sameContent(
            new ByteArrayInputStream(original),
            new ByteArrayInputStream(new byte[20]),
            original.length));
    var wifi = Route.numeric("192.168.20.1");
    var peer = Route.numeric("10.8.0.2");
    var tail = Route.numeric("100.101.55.200");
    require(Route.usable("wifi", true, false, wifi));
    require(!Route.usable("wifi", true, true, wifi));
    require(!Route.usable("wifi", false, false, wifi));
    require(Route.peer("wifi", wifi, true, "") && !Route.peer("wifi", wifi, false, ""));
    require(Route.usable("tail", false, true, tail) && !Route.usable("tail", false, false, tail));
    require(
        Route.tail(Route.numeric("100.64.0.0")) && Route.tail(Route.numeric("100.127.255.255")));
    require(
        !Route.tail(Route.numeric("100.63.255.255")) && !Route.tail(Route.numeric("100.128.0.0")));
    require(!Route.peer("tail", wifi, true, "") && !Route.usable("tail", true, true, wifi));
    require(Route.usable("vpn", false, true, peer) && !Route.usable("vpn", true, false, peer));
    require(
        Route.peer("vpn", peer, false, "10.8.0.2") && !Route.peer("vpn", peer, true, "10.8.0.3"));
    require(!Route.usable("vpn", false, true, Route.numeric("8.8.8.8")));
    require(BackupTransport.parse("https://100.100.2.3:8443/").equals("100.100.2.3"));
    for (String bad :
        List.of(
            "8.8.8.8",
            "010.0.2.1",
            "localhost",
            "127.0.0.1",
            "http://192.168.2.1",
            "10.0.0.2:22",
            "10.0.0.2/x")) {
      try {
        BackupTransport.parse(bad);
        throw new AssertionError(bad);
      } catch (Failure expected) {
      }
    }
    AtomicLong now = new AtomicLong(5_000L);
    class Memory implements Pairing.Store {
      String value = "{}";

      public String read() {
        return value;
      }

      public void write(String input) {
        value = input;
      }
    }
    Memory store = new Memory();
    Pairing p = new Pairing(now::get, now::get, store);
    Pairing.Profile profile = p.add("Tablet", "private");
    p.rotate(profile.id, true);
    String token = p.pair(p.code());
    require(!store.value.contains(token));
    p.rotate();
    String guest = p.pair(p.code());
    p.suspend();
    require(p.valid(token) && !p.valid(guest));
    p = new Pairing(now::get, now::get, store);
    require(p.valid(token) && !p.valid(guest));
    p.revokeId(p.get(token).id);
    require(!p.valid(token));
    p.rotate(profile.id, true);
    token = p.pair(p.code());
    now.addAndGet(Pairing.DAY * 30);
    require(!p.valid(token));
    Item file = new Item("abc", "movie.mp4", "", 42, 42, null);
    Catalog files = new Catalog(List.of(file));
    String link = p.link(file);
    require(p.resolve(link, files) == file);
    now.addAndGet(600_000);
    try {
      p.resolve(link, files);
      throw new AssertionError("Expired link");
    } catch (Failure expected) {
      require(expected.status == 404);
    }
    p.rotate(profile.id, true);
    token = p.pair(p.code());
    p.remove(profile.id);
    require(!p.valid(token));
    p.clear();
    require(new Pairing(now::get, now::get, store).count() == 0);
  }

  static void backup(Portal p) throws Exception {
    String host = "127.0.0.1";
    int port = Integer.parseInt(p.authority.split(":")[1]);
    String pin = new BackupTransport(host, port, null).discover();
    require(pin.matches("([A-F0-9]{2}:){31}[A-F0-9]{2}"));
    Pairing.Profile photos = p.pairing.add("Android phone", "backup");
    p.pairing.rotate(photos.id, true);
    String code = p.pairing.code();
    try {
      new BackupTransport(host, port, "wrong").pair(code);
      throw new AssertionError("Unpinned connection");
    } catch (SSLException expected) {
      require(p.pairing.code().equals(code));
    }
    BackupTransport client = new BackupTransport(host, port, pin);
    JSONObject reply = client.pair(code);
    String token = reply.getString("token");
    require(p.pairing.get(token).trusted && reply.getString("profile").equals(photos.id));
    client.post(token, "image.jpeg", 5, new ByteArrayInputStream("photo".getBytes()));
    p.pairing.revoke(token);
    try {
      client.post(token, "image2.jpeg", 5, new ByteArrayInputStream("photo".getBytes()));
      throw new AssertionError("Revoked sender");
    } catch (Failure expected) {
      require(expected.status == 401);
    }
  }
}
