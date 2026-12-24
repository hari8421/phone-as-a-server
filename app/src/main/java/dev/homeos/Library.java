package dev.homeos;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Metadata only. Each request opens its own seekable source at the requested offset. */
final class Library {
  interface Source {
    InputStream open(long offset) throws IOException;
  }

  static class Failure extends IOException {
    final int status;

    Failure(int status, String reason) {
      super(reason);
      this.status = status;
    }
  }

  static final class Item {
    final String id, name, type, kind, directory;
    final long size, modified;
    final Source source;

    Item(String id, String name, String directory, long size, long modified, Source source) {
      this.id = id;
      this.name = name;
      this.directory = directory;
      this.size = size;
      this.modified = modified;
      this.source = source;
      String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
      type =
          switch (ext) {
            case "mp4", "m4v" -> "video/mp4";
            case "mkv" -> "video/x-matroska";
            case "webm" -> "video/webm";
            case "mov" -> "video/quicktime";
            case "avi" -> "video/x-msvideo";
            case "ts", "mts", "m2ts" -> "video/mp2t";
            case "3gp", "3gpp" -> "video/3gpp";
            case "mpg", "mpeg", "vob" -> "video/mpeg";
            case "wmv" -> "video/x-ms-wmv";
            case "flv" -> "video/x-flv";
            case "ogv" -> "video/ogg";
            case "mp3" -> "audio/mpeg";
            case "m4a" -> "audio/mp4";
            case "aac" -> "audio/aac";
            case "flac" -> "audio/flac";
            case "wav" -> "audio/wav";
            case "ogg", "opus" -> "audio/ogg";
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "webp" -> "image/webp";
            case "avif" -> "image/avif";
            case "heic" -> "image/heic";
            case "heif" -> "image/heif";
            case "gif" -> "image/gif";
            case "vtt" -> "text/vtt";
            default -> "application/octet-stream";
          };
      kind =
          type.startsWith("video/")
              ? "movies"
              : type.startsWith("audio/")
                  ? "music"
                  : type.startsWith("image/") ? "images" : ext.equals("html") ? "apps" : "other";
    }

    JSONObject json() throws Exception {
      return new JSONObject()
          .put("id", id)
          .put("name", name)
          .put("dir", directory)
          .put("size", size)
          .put("modified", modified)
          .put("kind", kind);
    }
  }

  static final class Catalog {
    final Map<String, Item> items;
    final String json, sharedJson;
    final Map<String, Long> personalBytes;

    Catalog(List<Item> list) throws Exception {
      Map<String, Item> byId = new LinkedHashMap<>();
      Map<String, Long> usage = new HashMap<>();
      JSONArray entries = new JSONArray(), shared = new JSONArray();
      for (Item item : list) {
        byId.put(item.id, item);
        JSONObject metadata = item.json();
        entries.put(metadata);
        if (Pairing.Profile.shared(item)) shared.put(metadata);
        int end = item.directory.indexOf('/');
        if (end > 0 && item.directory.startsWith(Pairing.PRIVATE_PREFIX))
          usage.merge(item.directory.substring(0, end), item.size, Long::sum);
      }
      personalBytes = Collections.unmodifiableMap(usage);
      items = Collections.unmodifiableMap(byId);
      json = entries.toString();
      sharedJson = shared.length() == entries.length() ? json : shared.toString();
    }

    Item get(String id) throws Failure {
      Item item = items.get(id);
      if (item == null) throw new Failure(404, "File unavailable. Refresh your library.");
      return item;
    }
  }

  static final class Slice {
    static final Pattern RANGE = Pattern.compile("bytes=(\\d*)-(\\d*)", Pattern.CASE_INSENSITIVE);
    final long start, length, total;
    final boolean partial;

    Slice(long size, String range) throws Failure {
      total = size;
      partial = range != null;
      if (!partial) {
        start = 0;
        length = size;
        return;
      }
      Matcher m = RANGE.matcher(range);
      try {
        if (!m.matches() || size <= 0) throw new NumberFormatException();
        String a = m.group(1), b = m.group(2);
        start = a.isEmpty() ? Math.max(0, size - Long.parseLong(b)) : Long.parseLong(a);
        long end = a.isEmpty() || b.isEmpty() ? size - 1 : Math.min(size - 1, Long.parseLong(b));
        if (start > end) throw new NumberFormatException();
        length = end - start + 1;
      } catch (NumberFormatException bad) {
        throw new Failure(416, "Invalid range");
      }
    }

    String contentRange() {
      return "bytes " + start + "-" + (start + length - 1) + "/" + total;
    }
  }

  static InputStream bounded(InputStream in, long limit) {
    return new FilterInputStream(in) {
      long left = limit;

      @Override
      public int read() throws IOException {
        if (left <= 0) return -1;
        int b = super.read();
        if (b >= 0) left--;
        return b;
      }

      @Override
      public int read(byte[] buf, int off, int len) throws IOException {
        if (left <= 0) return -1;
        int n = super.read(buf, off, (int) Math.min(left, len));
        if (n > 0) left -= n;
        return n;
      }

      @Override
      public int available() throws IOException {
        return (int) Math.min(left, super.available());
      }

      @Override
      public long skip(long n) throws IOException {
        long skipped = super.skip(Math.min(left, n));
        left -= skipped;
        return skipped;
      }
    };
  }

  // A lost response must not make retries overwrite data or block an entire photo batch.
  static boolean sameContent(InputStream incoming, InputStream saved, long length)
      throws IOException {
    DataInputStream sent = new DataInputStream(incoming), existing = new DataInputStream(saved);
    byte[] a = new byte[32768], b = new byte[32768];
    while (length > 0) {
      int count = (int) Math.min(a.length, length);
      sent.readFully(a, 0, count);
      try {
        existing.readFully(b, 0, count);
      } catch (EOFException shorter) {
        return false;
      }
      if (!Arrays.equals(a, b)) return false;
      length -= count;
    }
    return saved.read() == -1;
  }

  static void copy(InputStream in, OutputStream out, long length) throws IOException {
    byte[] buf = new byte[65536];
    while (length > 0) {
      int n = in.read(buf, 0, (int) Math.min(length, buf.length));
      if (n < 0) throw new EOFException();
      out.write(buf, 0, n);
      length -= n;
    }
  }
}
