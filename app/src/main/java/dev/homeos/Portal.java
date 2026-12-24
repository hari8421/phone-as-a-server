package dev.homeos;

import static dev.homeos.Library.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;
import javax.net.ssl.*;
import org.json.JSONObject;

/** Small, one-request-per-socket HTTPS origin. No filesystem paths come from a client. */
final class Portal implements Closeable {
  interface Backend {
    Catalog catalog();

    byte[] artwork(Item item, boolean large) throws Exception;

    byte[] asset(String path) throws IOException;

    String api(String action, JSONObject body) throws Exception;

    void upload(Pairing.Profile profile, String name, long length, InputStream input)
        throws Exception;
  }

  static final Map<String, String> ASSETS =
      Map.of(
          "/",
          "text/html",
          "/server.js",
          "text/javascript",
          "/server.css",
          "text/css",
          "/gallery.js",
          "text/javascript",
          "/players.js",
          "text/javascript",
          "/players.css",
          "text/css",
          "/ui.css",
          "text/css",
          "/main.js",
          "text/javascript",
          "/hills.svg",
          "image/svg+xml",
          "/brand.svg",
          "image/svg+xml");
  static final String POLICY =
      "default-src 'none'; img-src 'self' data:; media-src 'self'; "
          + "style-src 'self' 'unsafe-inline'; script-src 'self'; connect-src 'self'; "
          + "frame-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
  private static final String APP_POLICY =
      "sandbox allow-scripts; default-src 'none'; "
          + "script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; "
          + "base-uri 'none'; form-action 'none'; frame-ancestors 'self'";
  private static final String COOKIE = "__Host-homeos";
  private static final String SESSION = "; Path=/; HttpOnly; Secure; SameSite=Strict";
  final Pairing pairing;
  final String authority;
  private final SSLServerSocket listener;
  private final Backend backend;
  private final Predicate<InetAddress> allowed;
  private final ThreadPoolExecutor workers =
      new ThreadPoolExecutor(0, 12, 20, TimeUnit.SECONDS, new SynchronousQueue<>());
  private final Set<Socket> active = ConcurrentHashMap.newKeySet();
  private final Runnable lost;
  private volatile boolean closed;
  private final Map<Socket, Pairing.Grant> clients = new ConcurrentHashMap<>();
  private final Set<Socket> downloads = ConcurrentHashMap.newKeySet();

  void cut(String key, boolean profile) {
    for (var connection : clients.entrySet()) {
      Pairing.Grant grant = connection.getValue();
      if (key.equals(profile ? grant.profile.id : grant.id)) quietClose(connection.getKey());
    }
  }

  void cutLinks() {
    for (Socket s : downloads) quietClose(s);
  }

  int connections() {
    return clients.size() + downloads.size();
  }

  Portal(
      SSLContext ssl,
      InetAddress address,
      int port,
      Predicate<InetAddress> allowed,
      Backend backend,
      Runnable lost,
      Pairing pairing)
      throws IOException {
    this.pairing = pairing;
    this.backend = backend;
    this.allowed = allowed;
    this.lost = lost;
    listener = (SSLServerSocket) ssl.getServerSocketFactory().createServerSocket(port, 16, address);
    listener.setEnabledProtocols(new String[] {"TLSv1.3", "TLSv1.2"});
    authority = address.getHostAddress() + ":" + listener.getLocalPort();
  }

  void start() {
    new Thread(
            () -> {
              try {
                while (!closed) {
                  SSLSocket s = (SSLSocket) listener.accept();
                  if (closed || !allowed.test(s.getInetAddress())) {
                    quietClose(s);
                    continue;
                  }
                  active.add(s);
                  try {
                    workers.execute(() -> serve(s));
                  } catch (RejectedExecutionException busy) {
                    active.remove(s);
                    quietClose(s);
                  }
                }
              } catch (IOException e) {
                if (!closed) lost.run();
              }
            },
            "HomeOS-accept")
        .start();
  }

  private static void quietClose(Closeable c) {
    try {
      c.close();
    } catch (IOException ignored) {
    }
  }

  @Override
  public void close() {
    closed = true;
    quietClose(listener);
    workers.shutdownNow();
    for (Socket s : active) quietClose(s);
  }

  private void serve(SSLSocket socket) {
    try (SSLSocket s = socket) {
      s.setSoTimeout(12000);
      s.startHandshake();
      InputStream in = new BufferedInputStream(s.getInputStream(), 16384);
      Response out = new Response(new BufferedOutputStream(s.getOutputStream(), 32768));
      try {
        handle(in, out, s);
      } catch (Exception e) {
        if (!out.started) {
          Failure f =
              e instanceof Failure
                  ? (Failure) e
                  : new Failure(500, "Could not complete request. Check the phone and retry.");
          out.json(f.status, "{\"error\":" + JSONObject.quote(f.getMessage()) + "}");
        }
      }
      out.stream.flush();
    } catch (IOException ignored) {
      /* Disconnected or seek superseded a stream. */
    } finally {
      clients.remove(socket);
      downloads.remove(socket);
      active.remove(socket);
    }
  }

  private static Failure bad() {
    return new Failure(400, "Invalid request.");
  }

  private static String line(InputStream in) throws IOException {
    StringBuilder buf = new StringBuilder();
    while (buf.length() < 8192) {
      int v = in.read();
      if (v == '\r' && in.read() == '\n') return buf.toString();
      if (v < 32 || v > 126) throw bad();
      buf.append((char) v);
    }
    throw bad();
  }

  private void handle(InputStream in, Response out, Socket socket) throws Exception {
    String[] request = line(in).split(" ", -1);
    if (request.length != 3 || !request[2].equals("HTTP/1.1")) throw bad();
    String path = request[1], method = request[0];
    Map<String, String> h = new HashMap<>();
    int remaining = 24576;
    while (true) {
      String raw = line(in);
      if (raw.isEmpty()) break;
      int colon = raw.indexOf(':');
      remaining -= raw.length();
      if (colon < 1 || remaining < 0 || h.size() > 80) throw bad();
      String key = raw.substring(0, colon).toLowerCase(Locale.ROOT);
      if (!key.matches("[a-z0-9_-]+") || h.put(key, raw.substring(colon + 1).trim()) != null)
        throw bad();
    }
    if (!authority.equals(h.get("host"))
        || h.containsKey("transfer-encoding")
        || h.containsKey("expect")) throw bad();
    if (h.containsKey("origin") && !("https://" + authority).equals(h.get("origin")))
      throw new Failure(403, "Origin blocked.");
    boolean post = method.equals("POST");
    out.head = method.equals("HEAD");
    if (!post && !method.equals("GET") && !out.head) throw new Failure(405, "Method blocked.");
    if (!post && ASSETS.containsKey(path)) {
      out.bytes(200, ASSETS.get(path) + "; charset=utf-8", backend.asset(path));
      return;
    }
    long length = 0;
    if (post) {
      if (!"1".equals(h.get("x-homeos"))) throw new Failure(403, "Browser header required.");
      String n = h.getOrDefault("content-length", "0");
      if (!n.matches("[0-9]{1,14}")) throw bad();
      length = Long.parseLong(n);
      if (!path.equals("/upload") && !path.equals("/backup") && length > 32768)
        throw new Failure(413, "Request too large.");
    }

    if (closed) throw new Failure(403, "Sharing has stopped.");
    if (post && (path.equals("/pair") || path.equals("/backup/pair"))) {
      String code = readJson(in, length).optString("code");
      boolean backup = path.equals("/backup/pair");
      String token = pairing.pair(code, backup);
      Pairing.Grant grant = pairing.get(token);
      if (grant == null) throw new Failure(401, "Pair again.");
      if (backup) {
        out.json(
            200,
            new JSONObject()
                .put("token", token)
                .put("profile", grant.profile.id)
                .put("until", grant.until)
                .toString());
        return;
      }
      out.extra =
          "Set-Cookie: "
              + COOKIE
              + "="
              + token
              + SESSION
              + (grant.trusted ? "; Max-Age=2592000" : "")
              + "\r\n";
      out.json(200, "{}");
      return;
    }
    if (!post && path.startsWith("/s/")) {
      downloads.add(socket);
      Item item = pairing.resolve(path.substring(3), backend.catalog());
      stream(item, "/save/" + item.id, h, out);
      return;
    }
    boolean backup = post && path.equals("/backup");
    String token = "";
    if (backup) {
      String auth = h.getOrDefault("authorization", "");
      if (auth.startsWith("Bearer ")) token = auth.substring(7);
    } else {
      for (String cookie : h.getOrDefault("cookie", "").split(";")) {
        String piece = cookie.trim();
        if (piece.startsWith(COOKIE + "=")) token = piece.substring(COOKIE.length() + 1);
      }
    }
    Pairing.Grant grant = pairing.get(token);
    if (grant == null || backup != grant.profile.backup())
      throw new Failure(401, "Pair this device with the phone.");
    clients.put(socket, grant);
    if (closed || !pairing.valid(token)) throw new Failure(401, "Access revoked.");
    Pairing.Profile profile = grant.profile;
    if (post && path.equals("/logout")) {
      pairing.revoke(token);
      out.extra = "Set-Cookie: " + COOKIE + "=; Max-Age=0" + SESSION + "\r\n";
      out.json(200, "{}");
      return;
    }
    if (post && (path.equals("/upload") || backup)) {
      if (!profile.writes()) throw new Failure(403, "This profile is read only.");
      String name = Names.valid(URLDecoder.decode(h.getOrDefault("x-name", ""), "UTF-8"));
      if (backup && (!Names.photo(name) || length > 512L * 1024 * 1024))
        throw new Failure(400, "Photo required (up to 512 MiB).");
      if (length <= 0 || length > 16L * 1024 * 1024 * 1024)
        throw new Failure(413, "Use a file between 1 byte and 16 GiB.");
      backend.upload(profile, name, length, in);
      out.json(201, "{}");
      return;
    }
    if (!post
        && (path.startsWith("/file/") || path.startsWith("/save/") || path.startsWith("/mini/"))) {
      Item item = backend.catalog().get(path.substring(6));
      if (!profile.sees(item)) throw new Failure(404, "File unavailable.");
      stream(item, path, h, out);
      return;
    }
    if (!post && (path.startsWith("/art/") || path.startsWith("/photo/"))) {
      boolean large = path.startsWith("/photo/");
      Item item = backend.catalog().get(path.substring(large ? 7 : 5));
      if (!profile.sees(item) || !Playback.hasPreview(item, large))
        throw new Failure(404, "Preview unavailable.");
      out.bytes(200, "image/jpeg", backend.artwork(item, large));
      return;
    }
    if (path.startsWith("/api/")) {
      String action = path.substring(5);
      if (!post && action.equals("state")) {
        JSONObject state = new JSONObject(backend.api("state", new JSONObject()));
        state
            .put("role", profile.role)
            .put("profile", profile.name)
            .put("profileId", profile.id)
            .put("sessionLabel", grant.id.substring(0, 5))
            .put("uploads", profile.writes() && state.optBoolean("uploads"));
        if (!profile.root().isEmpty()) state.put("folder", profile.name);
        if (!profile.family()) {
          for (String k : List.of("note", "revision", "ai", "devices")) state.remove(k);
          state.put("devices", new org.json.JSONArray());
        }
        out.json(200, state.toString());
        return;
      }
      if (!post && action.equals("library")) {
        out.json(200, profile.library(backend.catalog()));
        return;
      }
      if (post && action.equals("scan")) {
        if (profile.family()) backend.api("scan", new JSONObject());
        out.json(200, profile.library(backend.catalog()));
        return;
      }
      if (post && Set.of("device", "ask", "note").contains(action)) {
        if (!profile.family()) throw new Failure(403, "This action needs the household role.");
        out.json(200, backend.api(action, readJson(in, length)));
        return;
      }
    }
    throw new Failure(404, "Not found.");
  }

  private void stream(Item item, String path, Map<String, String> h, Response out)
      throws Exception {
    String type = item.type;
    if (path.startsWith("/mini/")) {
      if (!"iframe".equals(h.get("sec-fetch-dest"))
          || !item.kind.equals("apps")
          || item.size > 1048576)
        throw new Failure(403, "Only small HTML apps in the isolated viewer are allowed.");
      type = "text/html; charset=utf-8";
      out.policy = APP_POLICY;
    } else if (path.startsWith("/save/") || type.equals("application/octet-stream")) {
      type = "application/octet-stream";
      out.extra =
          "Content-Disposition: attachment; filename*=UTF-8''"
              + URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
              + "\r\n";
    }
    Slice slice;
    try {
      slice = new Slice(item.size, h.get("range"));
    } catch (Failure e) {
      out.extra = "Content-Range: bytes */" + item.size + "\r\n";
      throw e;
    }
    out.extra += "Accept-Ranges: bytes\r\n";
    if (slice.partial) out.extra += "Content-Range: " + slice.contentRange() + "\r\n";
    try (InputStream stream = out.head ? null : item.source.open(slice.start)) {
      out.headers(slice.partial ? 206 : 200, type, slice.length);
      if (!out.head) copy(stream, out.stream, slice.length);
    }
  }

  private static JSONObject readJson(InputStream in, long n) throws IOException {
    byte[] b = new byte[(int) n];
    new DataInputStream(in).readFully(b);
    try {
      return new JSONObject(new String(b, StandardCharsets.UTF_8));
    } catch (Exception e) {
      throw bad();
    }
  }

  private static final class Response {
    final OutputStream stream;
    String extra = "", policy = POLICY;
    boolean started, head;

    Response(OutputStream stream) {
      this.stream = stream;
    }

    void headers(int status, String type, long length) throws IOException {
      String reason =
          switch (status) {
            case 200 -> "OK";
            case 201 -> "Created";
            case 206 -> "Partial Content";
            default -> "Error";
          };
      String header =
          "HTTP/1.1 "
              + status
              + " "
              + reason
              + "\r\nContent-Type: "
              + type
              + "\r\nContent-Length: "
              + length
              + "\r\n"
              + "Connection: close\r\n"
              + "Cache-Control: no-store\r\n"
              + "X-Content-Type-Options: nosniff\r\n"
              + "Referrer-Policy: no-referrer\r\n"
              + "Content-Security-Policy: "
              + policy
              + "\r\n"
              + extra
              + "\r\n";
      started = true;
      stream.write(header.getBytes(StandardCharsets.US_ASCII));
    }

    void bytes(int status, String type, byte[] body) throws IOException {
      headers(status, type, body.length);
      if (!head) stream.write(body);
    }

    void json(int status, String json) throws IOException {
      bytes(status, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }
  }
}
