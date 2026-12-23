package dev.homeos;

import static dev.homeos.Library.*;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.*;
import javax.net.ssl.*;
import org.json.*;

/** Test fixture, only bound to IPv4 loopback. Uses the production HTTPS request handler. */
public final class TestHost implements Portal.Backend {
  final Path root;
  volatile Catalog index;
  volatile String note = "";
  volatile long revision;

  TestHost(Path root) throws Exception {
    this.root = root;
    scan();
  }

  public Catalog catalog() {
    return index;
  }

  private synchronized void scan() throws Exception {
    ArrayList<Item> entries = new ArrayList<>();
    try (var files = Files.list(root)) {
      for (Path p : files.sorted().toList()) {
        String n = p.getFileName().toString();
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(n.getBytes());
        entries.add(
            new Item(
                id,
                n,
                "",
                Files.size(p),
                0,
                offset -> {
                  FileInputStream f = new FileInputStream(p.toFile());
                  f.getChannel().position(offset);
                  return f;
                }));
      }
    }
    index = new Catalog(entries);
  }

  public byte[] asset(String path) throws IOException {
    return Files.readAllBytes(
        Path.of("app/src/main/assets" + (path.equals("/") ? "/index.html" : path)));
  }

  public void upload(String name, long length, InputStream in) throws Exception {
    try (OutputStream out =
        Files.newOutputStream(root.resolve(name), StandardOpenOption.CREATE_NEW)) {
      copy(in, out, length);
    }
    scan();
  }

  public synchronized String api(String action, JSONObject j) throws Exception {
    if (action.equals("library") || action.equals("scan")) return index.json;
    if (action.equals("note")) {
      note = j.getString("text");
      revision++;
      return "{}";
    }
    if (action.equals("device")) return "{}";
    if (!action.equals("state")) throw new Failure(404, "Invalid action.");
    return new JSONObject()
        .put("folder", "HomeOS")
        .put("battery", 84)
        .put("temperature", 31.5)
        .put("online", true)
        .put("name", "Pixel 6a")
        .put("uploads", true)
        .put("free", 45000000000L)
        .put("total", 128000000000L)
        .put(
            "devices",
            new JSONArray().put(new JSONObject().put("name", "Desk lamp").put("id", "lamp")))
        .put("revision", revision)
        .put("note", note)
        .toString();
  }

  private static void expiryTest() throws Exception {
    java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(100);
    Pairing pairing = new Pairing(now::get);
    pairing.rotate();
    String pin = pairing.code();
    now.addAndGet(300_000);
    try {
      pairing.pair(pin);
      throw new AssertionError("Expired pin accepted");
    } catch (Failure err) {
      if (err.status != 401) throw err;
    }
    pairing.rotate();
    String session = pairing.pair(pairing.code());
    if (!pairing.valid(session)) throw new AssertionError("New session invalid");
    now.addAndGet(43_200_000);
    if (pairing.valid(session) || pairing.count() != 0)
      throw new AssertionError("Expired session retained");
  }

  public static void main(String[] args) throws Exception {
    expiryTest();
    KeyStore keys = KeyStore.getInstance("PKCS12");
    try (var stream = Files.newInputStream(Path.of(args[0]))) {
      keys.load(stream, "testing".toCharArray());
    }
    KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    km.init(keys, "testing".toCharArray());
    SSLContext tls = SSLContext.getInstance("TLS");
    tls.init(km.getKeyManagers(), null, null);
    Portal p =
        new Portal(
            tls,
            InetAddress.getByName("127.0.0.1"),
            0,
            InetAddress::isLoopbackAddress,
            new TestHost(Path.of(args[1])),
            () -> System.exit(1),
            new Pairing(System::currentTimeMillis));
    p.start();
    System.out.println(p.authority + " " + p.pairing.code());
    while (System.in.read() != -1) {
      p.pairing.rotate();
      System.out.println(p.pairing.code());
    }
    p.close();
  }
}
