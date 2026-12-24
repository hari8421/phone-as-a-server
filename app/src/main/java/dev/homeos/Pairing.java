package dev.homeos;

import static dev.homeos.Library.*;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.LongSupplier;
import org.json.*;

/** Only token digests leave process memory on the server. Each grant belongs to one profile. */
final class Pairing {
  interface Store {
    String read();

    void write(String value);
  }

  static final String PRIVATE_PREFIX = "HomeOS-user-";
  static final long DAY = 86400000L;

  static final class Profile {
    final String id, name, role;

    Profile(String id, String name, String role) {
      this.id = id;
      this.name = name;
      this.role = role;
    }

    boolean family() {
      return role.equals("family");
    }

    boolean backup() {
      return role.equals("backup");
    }

    boolean writes() {
      return Set.of("family", "private", "backup", "contributor").contains(role);
    }

    String root() {
      return (role.equals("private") || backup()) ? PRIVATE_PREFIX + id : "";
    }

    static boolean shared(Item f) {
      return !f.directory.regionMatches(true, 0, PRIVATE_PREFIX, 0, PRIVATE_PREFIX.length());
    }

    boolean sees(Item f) {
      if (backup()) return false;
      if (!root().isEmpty()) return f.directory.startsWith(root() + "/");
      return shared(f);
    }

    String library(Catalog catalog) throws Exception {
      if (backup()) return "[]";
      if (root().isEmpty()) return catalog.sharedJson;
      JSONArray rows = new JSONArray();
      for (Item item : catalog.items.values())
        if (sees(item)) {
          JSONObject row = item.json();
          if (!root().isEmpty()) row.put("dir", item.directory.substring(root().length() + 1));
          rows.put(row);
        }
      return rows.toString();
    }

    JSONObject json() throws JSONException {
      return new JSONObject().put("id", id).put("name", name).put("role", role).put("root", root());
    }
  }

  static final class Grant {
    final String id;
    final Profile profile;
    final long until, deadline;
    final boolean trusted;
    long used;

    Grant(String id, Profile p, long until, long deadline, boolean trusted, long used) {
      this.id = id;
      profile = p;
      this.until = until;
      this.deadline = deadline;
      this.trusted = trusted;
      this.used = used;
    }
  }

  private record Link(String file, long until, long modified, long size) {}

  private final SecureRandom rng = new SecureRandom();
  private final Map<String, Profile> profiles = new LinkedHashMap<>();
  private final Map<String, Grant> sessions = new LinkedHashMap<>();
  private final Map<String, Link> links = new HashMap<>();
  private final Deque<Long> failures = new ArrayDeque<>();
  private final LongSupplier clock, wall;
  private final Store store;
  private String pin = "";
  private long expiry;
  private Profile pending;
  private boolean remember;
  private static final Profile GUEST = new Profile("guest", "Guest", "viewer");

  Pairing(LongSupplier clock) {
    this(clock, System::currentTimeMillis, null);
  }

  Pairing(LongSupplier clock, LongSupplier wall, Store store) {
    this.clock = clock;
    this.wall = wall;
    this.store = store;
    profiles.put(GUEST.id, GUEST);
    pending = GUEST;
    if (store == null) return;
    try {
      JSONObject data = new JSONObject(store.read());
      JSONArray people = data.optJSONArray("people");
      if (people != null)
        for (int i = 0; i < people.length(); i++) {
          JSONObject o = people.getJSONObject(i);
          Profile p = new Profile(o.getString("id"), o.getString("name"), o.getString("role"));
          if (!p.id.equals("guest")
              && Set.of("viewer", "contributor", "family", "private", "backup").contains(p.role))
            profiles.put(p.id, p);
        }
      JSONArray saved = data.optJSONArray("saved");
      if (saved != null)
        for (int i = 0; i < saved.length(); i++) {
          JSONObject o = saved.getJSONObject(i);
          Profile p = profiles.get(o.getString("profile"));
          long until = o.getLong("until"), left = until - wall.getAsLong();
          if (p != null && left > 0 && left <= 30 * DAY)
            sessions.put(
                o.getString("hash"),
                new Grant(o.getString("id"), p, until, now() + left, true, o.getLong("used")));
        }
    } catch (JSONException e) {
      sessions.clear();
    }
  }

  private void persist() {
    if (store == null) return;
    try {
      JSONArray people = new JSONArray(), saved = new JSONArray();
      for (Profile p : profiles.values()) if (p != GUEST) people.put(p.json());
      for (Map.Entry<String, Grant> pair : sessions.entrySet()) {
        Grant g = pair.getValue();
        if (g.trusted)
          saved.put(
              new JSONObject()
                  .put("id", g.id)
                  .put("hash", pair.getKey())
                  .put("profile", g.profile.id)
                  .put("until", g.until)
                  .put("used", g.used));
      }
      store.write(new JSONObject().put("people", people).put("saved", saved).toString());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  static String digest(String raw) {
    try {
      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(
              MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private String secret() {
    byte[] b = new byte[32];
    rng.nextBytes(b);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  private long now() {
    return clock.getAsLong();
  }

  synchronized Profile add(String name, String role) throws Failure {
    name = name.trim();
    if (profiles.size() >= 21
        || name.isEmpty()
        || name.length() > 36
        || !Set.of("viewer", "family", "private", "backup", "contributor").contains(role))
      throw new Failure(400, "Use a name up to 36 characters and a valid role. Maximum 20 people.");
    for (Profile p : profiles.values())
      if (p.name.equalsIgnoreCase(name)) throw new Failure(409, "Use a different name.");
    Profile p = new Profile(UUID.randomUUID().toString().substring(0, 12), name, role);
    profiles.put(p.id, p);
    persist();
    return p;
  }

  synchronized void remove(String id) {
    if ("guest".equals(id)) return;
    profiles.remove(id);
    if (pending.id.equals(id)) pin = "";
    sessions.values().removeIf(g -> g.profile.id.equals(id));
    persist();
  }

  synchronized void rotate() {
    issue(GUEST, false);
  }

  synchronized void rotate(String id, boolean trust) throws Failure {
    Profile p = profiles.get(id);
    if (p == null) throw new Failure(404, "Profile no longer available.");
    issue(p, p.backup() || (trust && p != GUEST));
  }

  private void issue(Profile p, boolean trust) {
    pending = p;
    remember = trust;
    pin = String.format(Locale.ROOT, "%08d", rng.nextInt(100000000));
    expiry = now() + 300000;
  }

  synchronized String code() {
    return expiry > now() ? pin : "";
  }

  synchronized long seconds() {
    return code().isEmpty() ? 0 : 1 + (expiry - now()) / 1000;
  }

  private boolean live(Grant g) {
    return g != null && g.deadline > now() && g.until > wall.getAsLong();
  }

  synchronized int count() {
    if (sessions.values().removeIf(g -> !live(g))) persist();
    return sessions.size();
  }

  synchronized String pair(String candidate) throws Failure {
    return pair(candidate, false);
  }

  synchronized String pair(String candidate, boolean backup) throws Failure {
    long t = now();
    while (!failures.isEmpty() && t - failures.getFirst() >= 60000) failures.removeFirst();
    if (failures.size() >= 6) throw new Failure(429, "Try again in a minute.");
    if (code().isEmpty() || !pin.equals(candidate) || pending.backup() != backup) {
      failures.addLast(t);
      throw new Failure(401, "Check the pairing code and profile type on the server.");
    }
    if (count() >= 24)
      throw new Failure(409, "Session limit reached. Revoke an old session on the server.");
    String token = secret();
    long life = remember ? 30 * DAY : DAY / 2;
    sessions.put(
        digest(token),
        new Grant(
            UUID.randomUUID().toString(),
            pending,
            wall.getAsLong() + life,
            t + life,
            remember,
            wall.getAsLong()));
    pin = "";
    persist();
    return token;
  }

  synchronized Grant get(String token) {
    if (token == null || token.length() != 43) return null;
    Grant g = sessions.get(digest(token));
    if (!live(g)) return null;
    g.used = wall.getAsLong();
    return g;
  }

  synchronized boolean valid(String token) {
    return get(token) != null;
  }

  synchronized void revoke(String token) {
    sessions.remove(digest(token));
    persist();
  }

  synchronized void revokeId(String id) {
    sessions.values().removeIf(g -> g.id.equals(id));
    persist();
  }

  synchronized void suspend() {
    sessions.values().removeIf(g -> !g.trusted);
    links.clear();
    pin = "";
    persist();
  }

  synchronized void clear() {
    sessions.clear();
    suspend();
  }

  synchronized void clearLinks() {
    links.clear();
  }

  synchronized String link(Item file) throws Failure {
    expireLinks();
    if (links.size() >= 20) throw new Failure(409, "Revoke old links before creating more.");
    String key = secret();
    links.put(digest(key), new Link(file.id, now() + 600000, file.modified, file.size));
    return key;
  }

  private void expireLinks() {
    links.values().removeIf(l -> l.until <= now());
  }

  synchronized Item resolve(String token, Catalog catalog) throws Failure {
    expireLinks();
    Link link = links.get(digest(token));
    if (link == null) throw new Failure(404, "File link unavailable or expired.");
    Item f = catalog.get(link.file);
    if (f.modified != link.modified || f.size != link.size)
      throw new Failure(404, "File changed. Request a new link.");
    return f;
  }

  synchronized JSONObject describe() throws Exception {
    count();
    expireLinks();
    JSONArray people = new JSONArray(), active = new JSONArray();
    for (Profile p : profiles.values()) people.put(p.json());
    for (Grant g : sessions.values())
      active.put(
          new JSONObject()
              .put("name", g.profile.name)
              .put("role", g.profile.role)
              .put("id", g.id)
              .put("used", g.used)
              .put("until", g.until)
              .put("trusted", g.trusted));
    return new JSONObject()
        .put("people", people)
        .put("active", active)
        .put("links", links.size())
        .put("codeName", pending.name)
        .put("codeRole", pending.role)
        .put("remember", remember);
  }
}
