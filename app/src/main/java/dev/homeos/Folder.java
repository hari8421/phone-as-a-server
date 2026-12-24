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
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** One user-granted document tree, no general files or media permission. */
final class Folder {
  private final ContentResolver resolver;
  private final SharedPreferences prefs;
  private final AtomicBoolean writing = new AtomicBoolean();
  private final ScheduledExecutorService scans = Executors.newSingleThreadScheduledExecutor();
  private ScheduledFuture<?> pending;
  private final Object scanLock = new Object();
  volatile String name = "", warning = "";
  volatile boolean scanning;
  volatile Catalog index;
  volatile Uri tree;
  private final Map<String, Uri> locations = new HashMap<>(), directories = new LinkedHashMap<>();
  private final Map<String, String> trashed = new LinkedHashMap<>();
  private final Map<String, String> paths = new HashMap<>();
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
        String document = DocumentsContract.getTreeDocumentId(next);
        if (Arrays.stream(document.split("[:/]")).anyMatch(Names::reserved))
          throw new Failure(
              400, "Choose a shared folder outside HomeOS private and temporary folders.");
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
        locations.clear();
        directories.clear();
        trashed.clear();
        paths.clear();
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
    directories.put(path, DocumentsContract.buildDocumentUriUsingTree(tree, id));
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
            || title.startsWith(Names.PART)
            || title.contains("/")) continue;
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
        locations.put(opaque, uri);
        paths.put(opaque, path);
        if (title.startsWith(Names.TRASH)) {
          trashed.put(opaque, title.substring(Names.TRASH.length()));
          continue;
        }
        rows.add(
            new Item(opaque, title, path, size, c.getLong(4), offset -> open(uri, offset, size)));
      }
    }
    for (Map.Entry<String, String> dir : dirs.entrySet()) {
      collect(dir.getKey(), path + dir.getValue() + "/", depth + 1, rows, seen);
      if (rows.size() >= LIMIT || seen.size() > 250) break;
    }
  }

  // Local owner only. Never accept a filesystem path or an arbitrary URI from JavaScript.
  Uri document(Item item) throws Failure {
    synchronized (scanLock) {
      Uri uri = locations.get(item.id);
      Item current = index.get(item.id);
      if (uri == null
          || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
          || current.size != item.size
          || current.modified != item.modified
          || !current.name.equals(item.name))
        throw new Failure(404, "File changed. Refresh the library.");
      return uri;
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

  org.json.JSONObject manager() throws Exception {
    synchronized (scanLock) {
      org.json.JSONArray bin = new org.json.JSONArray();
      for (String id : trashed.keySet())
        bin.put(
            new org.json.JSONObject().put("id", id).put("file", paths.get(id) + trashed.get(id)));
      return new org.json.JSONObject()
          .put("folders", new org.json.JSONArray(directories.keySet()))
          .put("trash", bin);
    }
  }

  private Uri lookup(Uri parent, String name, boolean needFolder) throws Exception {
    Uri list =
        DocumentsContract.buildChildDocumentsUriUsingTree(
            tree, DocumentsContract.getDocumentId(parent));
    try (Cursor c = resolver.query(list, COLUMNS, null, null, null)) {
      if (c == null) throw new IOException();
      while (c.moveToNext()) {
        if (!name.equalsIgnoreCase(c.getString(1))) continue;
        if (needFolder
            && (!name.equals(c.getString(1)) || !Document.MIME_TYPE_DIR.equals(c.getString(2))))
          throw new Failure(409, "Private folder name is occupied.");
        return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0));
      }
    }
    return null;
  }

  private Uri subfolder(Uri parent, String name) throws Exception {
    Uri existing = lookup(parent, name, true);
    if (existing != null) return existing;
    Uri created = DocumentsContract.createDocument(resolver, parent, Document.MIME_TYPE_DIR, name);
    if (created == null || !created.equals(lookup(parent, name, true)))
      throw new Failure(409, "Cannot create this folder.");
    return created;
  }

  void manage(org.json.JSONObject request) throws Exception {
    synchronized (scanLock) {
      if (tree == null || writing.get())
        throw new Failure(409, "Choose a folder or wait for uploads.");
      String op = request.optString("op"),
          id = request.optString("id"),
          dest = request.optString("dir");
      Uri parent = directories.get(dest);
      if (op.equals("mkdir")) {
        if (parent == null) throw new Failure(404, "Refresh to find this folder.");
        subfolder(parent, Names.valid(request.optString("name")));
      } else {
        Uri file = locations.get(id);
        if (file == null) throw new Failure(404, "File moved. Refresh the library.");
        Uri from = directories.get(paths.get(id));
        if (op.equals("move")) {
          Item item = index.get(id);
          if (parent == null || parent.equals(from))
            throw new Failure(400, "Choose a different folder.");
          if (lookup(parent, item.name, false) != null)
            throw new Failure(409, "That name already exists.");
          if (DocumentsContract.moveDocument(resolver, file, from, parent) == null)
            throw new IOException();
        } else {
          String name =
              switch (op) {
                case "rename" -> {
                  index.get(id);
                  yield Names.valid(request.optString("name"));
                }
                case "trash" -> Names.TRASH + index.get(id).name;
                case "restore" -> trashed.get(id);
                default -> null;
              };
          if (name == null
              || name.isBlank()
              || name.startsWith(".")
              || name.contains("/")
              || name.contains("\\")) throw new Failure(400, "Cannot rename this file.");
          if (lookup(from, name, false) != null)
            throw new Failure(409, "That name exists. Rename the other file first.");
          if (DocumentsContract.renameDocument(resolver, file, name) == null)
            throw new IOException();
        }
      }
      scan();
    }
  }

  private void updateIndex(boolean photos) {
    if (!photos) {
      scan();
      return;
    }
    // Photos are owner-only. Batch rapid transfers into one scan instead of reindexing per file.
    if (pending != null) pending.cancel(false);
    pending = scans.schedule(this::scan, 3, TimeUnit.SECONDS);
  }

  void upload(String file, long length, InputStream input, Pairing.Profile profile)
      throws Exception {
    if (!writing.compareAndSet(false, true))
      throw new Failure(409, "One upload at a time. Please retry.");
    Uri partial = null;
    try {
      Uri selected;
      synchronized (scanLock) {
        selected = tree;
      }
      if (selected == null) throw new Failure(409, "Choose a folder first.");
      if (Environment.getDataDirectory().getUsableSpace() < length + 512L * 1024 * 1024)
        throw new Failure(507, "Keep at least 512 MiB free on the phone.");

      Uri root =
          DocumentsContract.buildDocumentUriUsingTree(
              selected, DocumentsContract.getTreeDocumentId(selected));
      if (!profile.root().isEmpty()) root = subfolder(root, profile.root());
      Uri existing = lookup(root, file, false);
      if (existing != null) {
        if (profile.backup()) {
          try (InputStream saved = resolver.openInputStream(existing)) {
            if (saved != null && sameContent(input, saved, length)) {
              updateIndex(true);
              return;
            }
          }
        }
        throw new Failure(409, "That name is in use. Rename your file and retry.");
      }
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
      if (lookup(root, file, false) != null)
        throw new Failure(409, "That name is in use. Rename your file and retry.");
      if (DocumentsContract.renameDocument(resolver, partial, file) == null)
        throw new IOException();
      partial = null;
      updateIndex(profile.backup());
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
