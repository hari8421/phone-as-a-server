package dev.homeos;

import static dev.homeos.Library.Failure;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import javax.net.ssl.*;
import org.json.JSONObject;

/** Certificate pin is checked during TLS, before any HTTP data. Discovery always rejects trust. */
final class BackupTransport {
  static final class Pin implements X509TrustManager {
    final String expected;
    volatile String seen;

    Pin(String expected) {
      this.expected = expected;
    }

    @Override
    public X509Certificate[] getAcceptedIssuers() {
      return new X509Certificate[0];
    }

    @Override
    public void checkClientTrusted(X509Certificate[] c, String a) throws CertificateException {
      throw new CertificateException();
    }

    @Override
    public void checkServerTrusted(X509Certificate[] c, String a) throws CertificateException {
      if (c == null || c.length == 0) throw new CertificateException();
      c[0].checkValidity();
      try {
        StringJoiner result = new StringJoiner(":");
        for (byte b : MessageDigest.getInstance("SHA-256").digest(c[0].getEncoded()))
          result.add(String.format(Locale.ROOT, "%02X", b));
        seen = result.toString();
        if (expected == null || !expected.equals(seen))
          throw new CertificateException("Check the fingerprint on your server.");
      } catch (NoSuchAlgorithmException e) {
        throw new CertificateException(e);
      }
    }
  }

  private final String ip;
  private final int port;
  private final SSLContext tls;
  private final Pin pin;
  private volatile Socket open;
  private volatile boolean cancelled;

  static String parse(String address) throws Failure {
    String ip = address.trim().replaceFirst("^https://", "").replaceFirst("(:8443)?/?$", "");
    InetAddress host = Route.numeric(ip);
    if (!Route.private4(host) && !Route.tail(host))
      throw new Failure(
          400, "Enter the server’s private IPv4 address or its HTTPS address on port 8443.");
    return ip;
  }

  BackupTransport(String ip, String fingerprint) throws Exception {
    this(parse(ip), 8443, fingerprint);
  }

  BackupTransport(String ip, int port, String fingerprint) throws Exception {
    this.ip = ip;
    this.port = port;
    pin = new Pin(fingerprint);
    tls = SSLContext.getInstance("TLS");
    tls.init(null, new TrustManager[] {pin}, null);
  }

  void cancel() {
    cancelled = true;
    try {
      Socket s = open;
      if (s != null) s.close();
    } catch (IOException ignored) {
    }
  }

  String discover() throws Exception {
    try (SSLSocket s = connect()) {
      throw new IOException("Discovery never permits data.");
    } catch (SSLException reject) {
      if (pin.seen != null) return pin.seen;
      throw reject;
    }
  }

  private SSLSocket connect() throws Exception {
    SSLSocket s = (SSLSocket) tls.getSocketFactory().createSocket();
    open = s;
    try {
      if (cancelled) throw new InterruptedIOException();
      s.connect(new InetSocketAddress(Route.numeric(ip), port), 8000);
      s.setSoTimeout(45000);
      s.startHandshake();
      if (pin.expected == null || !pin.expected.equals(pin.seen))
        throw new SSLHandshakeException("Fingerprint mismatch.");
      return s;
    } catch (Exception e) {
      try {
        s.close();
      } catch (Exception ignored) {
      }
      throw e;
    }
  }

  JSONObject pair(String code) throws Exception {
    byte[] data = new JSONObject().put("code", code).toString().getBytes(StandardCharsets.UTF_8);
    return post(null, null, data.length, new ByteArrayInputStream(data));
  }

  JSONObject post(String token, String name, long length, InputStream input) throws Exception {
    if (token != null && !token.matches("[A-Za-z0-9_-]{43}"))
      throw new Failure(401, "Pair the backup device again.");
    try (SSLSocket s = connect()) {
      String headers =
          "POST "
              + (token == null ? "/backup/pair" : "/backup")
              + " HTTP/1.1\r\nHost: "
              + ip
              + ":"
              + port
              + "\r\nX-HomeOS: 1\r\nConnection: close\r\nContent-Length: "
              + length
              + "\r\n"
              + (token == null
                  ? "Content-Type: application/json\r\n"
                  : "Authorization: Bearer "
                      + token
                      + "\r\nX-Name: "
                      + URLEncoder.encode(name, "UTF-8")
                      + "\r\n")
              + "\r\n";
      OutputStream out = s.getOutputStream();
      out.write(headers.getBytes(StandardCharsets.US_ASCII));
      Library.copy(input, out, length);
      out.flush();
      BufferedReader r =
          new BufferedReader(
              new InputStreamReader(
                  new BufferedInputStream(s.getInputStream()), StandardCharsets.UTF_8));
      String status = r.readLine();
      if (status == null || !status.startsWith("HTTP/1.1 ")) throw new IOException();
      int value = Integer.parseInt(status.split(" ")[1]);
      for (int i = 0; i < 32; i++) {
        String h = r.readLine();
        if (h == null || h.length() > 8192) throw new IOException();
        if (h.isEmpty()) break;
      }
      String line = r.readLine();
      if (line == null || line.length() > 4096) throw new IOException();
      JSONObject body = new JSONObject(line);
      if (value != 200 && value != 201)
        throw new Failure(value, body.optString("error", "The server rejected a backup."));
      return body;
    }
  }
}
