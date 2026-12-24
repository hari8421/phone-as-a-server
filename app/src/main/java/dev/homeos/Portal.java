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

    byte[] asset(String path) throws IOException;

    String api(String action, JSONObject body) throws Exception;

    void upload(String name, long length, InputStream input) throws Exception;
  }

  static final Map<String, String> ASSETS =
      Map.of(
          "/",
          "text/html",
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
    pairing.rotate();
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
    pairing.clear();
  }

  private void serve(SSLSocket socket) {
    try (SSLSocket s = socket) {
      s.setSoTimeout(12000);
      s.startHandshake();
      InputStream in = new BufferedInputStream(s.getInputStream(), 16384);
      Response out = new Response(new BufferedOutputStream(s.getOutputStream(), 32768));
      try {
        handle(in, out);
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

  private void handle(InputStream in, Response out) throws Exception {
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
      if (!path.equals("/upload") && length > 32768) throw new Failure(413, "Request too large.");
    }
    if (post && path.equals("/pair")) {
      String code = readJson(in, length).optString("code");
      if (closed) throw new Failure(403, "Sharing has stopped.");
      String token = pairing.pair(code);
      out.extra = "Set-Cookie: " + COOKIE + "=" + token + SESSION + "\r\n";
      out.json(200, "{}");
      return;
    }
    String token = "";
    for (String cookie : h.getOrDefault("cookie", "").split(";")) {
      String piece = cookie.trim();
      if (piece.startsWith(COOKIE + "=")) token = piece.substring(COOKIE.length() + 1);
    }
    if (closed || !pairing.valid(token))
      throw new Failure(401, "Pair this browser with the phone.");
    if (post && path.equals("/logout")) {
      pairing.revoke(token);
      out.extra = "Set-Cookie: " + COOKIE + "=; Max-Age=0" + SESSION + "\r\n";
      out.json(200, "{}");
      return;
    }
    if (post && path.equals("/upload")) {
      String name = URLDecoder.decode(h.getOrDefault("x-name", ""), "UTF-8");
      if (name.isBlank()
          || name.startsWith(".")
          || name.length() > 180
          || name.matches("(?s).*[\\\\/:\\p{Cntrl}].*"))
        throw new Failure(400, "Use a shorter, plain file name.");
      if (length <= 0 || length > 16L * 1024 * 1024 * 1024)
        throw new Failure(413, "Files must be between 1 byte and 16 GiB.");
      backend.upload(name, length, in);
      out.json(201, "{}");
      return;
    }
    if (!post
        && (path.startsWith("/file/") || path.startsWith("/save/") || path.startsWith("/mini/"))) {
      Item item = backend.catalog().get(path.substring(6));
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
      return;
    }
    if (path.startsWith("/api/")) {
      String action = path.substring(5);
      if (!post && (action.equals("state") || action.equals("library"))) {
        out.json(200, backend.api(action, new JSONObject()));
        return;
      }
      if (post && Set.of("scan", "device", "ask", "note").contains(action)) {
        out.json(200, backend.api(action, readJson(in, length)));
        return;
      }
    }
    throw new Failure(404, "Not found.");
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
