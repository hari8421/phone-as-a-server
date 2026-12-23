package dev.homeos;

import static dev.homeos.Library.*;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** One user-granted document tree, no general files or media permission. */
final class Folder {
  private final ContentResolver resolver;
  private final SharedPreferences prefs;
  private final AtomicBoolean writing = new AtomicBoolean();
  private final Object scanLock = new Object();
  volatile String name = "", warning = "";
  volatile boolean scanning;
  volatile Catalog index;
  volatile Uri tree;
  private static final int LIMIT = 3000;
  private static final String[] COLUMNS = {
    Document.COLUMN_DOCUMENT_ID,
    Document.COLUMN_DISPLAY_NAME,
    Document.COLUMN_MIME_TYPE,
    Document.COLUMN_SIZE,
    Document.COLUMN_LAST_MODIFIED
  };

  Folder(Context ctx, SharedPreferences prefs) {
    resolver = ctx.getContentResolver();
    this.prefs = prefs;
    try {
      index = new Catalog(Collections.emptyList());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    String saved = prefs.getString("tree", null);
    if (saved != null) {
      tree = Uri.parse(saved);
      name = prefs.getString("name", "Shared folder");
    }
  }

  void select(Uri next, int flags) throws Exception {
    synchronized (scanLock) {
      if (writing.get()) throw new Failure(409, "Wait for the upload to finish.");
      Uri old = tree;
      if (next != null) {
        resolver.takePersistableUriPermission(next, flags);
        name = DocumentsContract.getTreeDocumentId(next).replaceFirst("^.*[:/]", "");
        if (name.isEmpty()) name = "Shared folder";
      } else name = "";
      tree = next;
      index = new Catalog(Collections.emptyList());
      prefs
          .edit()
          .putString("tree", next == null ? null : next.toString())
          .putString("name", name)
          .apply();
      if (old != null && !old.equals(next)) {
        try {
          resolver.releasePersistableUriPermission(
              old, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException ignored) {
        }
      }
      scan();
    }
  }

  void scan() {
    synchronized (scanLock) {
      scanning = true;
      try {
        warning = "";
        if (tree == null) return;
        List<Item> rows = new ArrayList<>();
        collect(DocumentsContract.getTreeDocumentId(tree), "", 0, rows, new HashSet<>());
        rows.sort((a, b) -> Long.compare(b.modified, a.modified));
        index = new Catalog(rows);
      } catch (Exception e) {
        warning = "Cannot read this folder. Stop sharing and select a local folder again.";
        try {
          index = new Catalog(Collections.emptyList());
        } catch (Exception ignored) {
        }
      } finally {
        scanning = false;
      }
    }
  }

  private void collect(String id, String path, int depth, List<Item> rows, Set<String> seen)
      throws Exception {
    if (!seen.add(id)) return;
    if (seen.size() > 250 || depth > 5) {
      warning = "Some subfolders were skipped. Choose a smaller folder.";
      return;
    }
    Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
    Map<String, String> dirs = new LinkedHashMap<>();
    try (Cursor c = resolver.query(children, COLUMNS, null, null, null)) {
      if (c == null) throw new IOException();
      while (c.moveToNext()) {
        if (rows.size() >= LIMIT) {
          warning = "Showing the first 3,000 files. Choose a smaller folder.";
          return;
        }
        String key = c.getString(0), title = c.getString(1);
        if (key == null
            || title == null
            || title.startsWith(".")
            || title.startsWith("HomeOS-part-")) continue;
        if (Document.MIME_TYPE_DIR.equals(c.getString(2))) {
          dirs.put(key, title);
          continue;
        }
        if (c.isNull(3) || c.getLong(3) < 0) {
          warning = "Skipped files without a known size. Use local storage.";
          continue;
        }
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, key);
        String opaque =
            Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                    MessageDigest.getInstance("SHA-256")
                        .digest(uri.toString().getBytes(StandardCharsets.UTF_8)));
        long size = c.getLong(3);
        rows.add(
            new Item(opaque, title, path, size, c.getLong(4), offset -> open(uri, offset, size)));
      }
    }
    for (Map.Entry<String, String> dir : dirs.entrySet()) {
      collect(dir.getKey(), path + dir.getValue() + "/", depth + 1, rows, seen);
      if (rows.size() >= LIMIT || seen.size() > 250) break;
    }
  }

  private InputStream open(Uri uri, long offset, long expected) throws IOException {
    ParcelFileDescriptor fd = resolver.openFileDescriptor(uri, "r");
    if (fd == null) throw new IOException();
    FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd);
    try {
      long actual = fd.getStatSize();
      if (actual >= 0 && actual != expected)
        throw new Failure(409, "File changed. Refresh the library.");
      if (offset > 0) in.getChannel().position(offset);
      return in;
    } catch (Exception e) {
      in.close();
      throw e;
    }
  }

  void upload(String file, long length, InputStream input) throws Exception {
    if (!writing.compareAndSet(false, true))
      throw new Failure(409, "One upload at a time. Please retry.");
    Uri partial = null;
    try {
      Uri selected = tree;
      if (selected == null) throw new Failure(409, "Choose a folder first.");
      if (Environment.getDataDirectory().getUsableSpace() < length + 512L * 1024 * 1024)
        throw new Failure(507, "Keep at least 512 MiB free on the phone.");
      for (Item i : index.items.values())
        if (i.directory.isEmpty() && file.equalsIgnoreCase(i.name))
          throw new Failure(409, "That name is in use. Rename your file and retry.");
      Uri root =
          DocumentsContract.buildDocumentUriUsingTree(
              selected, DocumentsContract.getTreeDocumentId(selected));
      partial =
          DocumentsContract.createDocument(
              resolver,
              root,
              "application/octet-stream",
              "HomeOS-part-" + UUID.randomUUID() + ".part");
      if (partial == null) throw new IOException();
      try (OutputStream out = resolver.openOutputStream(partial, "w")) {
        if (out == null) throw new IOException();
        copy(input, out, length);
      }
      if (DocumentsContract.renameDocument(resolver, partial, file) == null)
        throw new IOException();
      partial = null;
      scan();
    } finally {
      if (partial != null)
        try {
          DocumentsContract.deleteDocument(resolver, partial);
        } catch (Exception ignored) {
        }
      writing.set(false);
    }
  }
}
