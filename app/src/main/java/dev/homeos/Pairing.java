package dev.homeos;

import java.security.SecureRandom;
import java.util.*;
import java.util.function.LongSupplier;

final class Pairing {
  private final SecureRandom rng = new SecureRandom();
  private final Map<String, Long> sessions = new HashMap<>();
  private final Deque<Long> failures = new ArrayDeque<>();
  private String pin = "";
  private long expiry;
  private final LongSupplier clock;

  Pairing(LongSupplier clock) {
    this.clock = clock;
  }

  private long now() {
    return clock.getAsLong();
  }

  synchronized void rotate() {
    pin = String.format(Locale.ROOT, "%08d", rng.nextInt(100000000));
    expiry = now() + 300_000;
  }

  synchronized String code() {
    return expiry > now() ? pin : "";
  }

  synchronized long seconds() {
    return code().isEmpty() ? 0 : 1 + (expiry - now()) / 1000;
  }

  synchronized int count() {
    long t = now();
    sessions.values().removeIf(until -> until <= t);
    return sessions.size();
  }

  synchronized String pair(String candidate) throws Library.Failure {
    long t = now();
    while (!failures.isEmpty() && t - failures.getFirst() >= 60_000) failures.removeFirst();
    if (failures.size() >= 6) throw new Library.Failure(429, "Try again in a minute.");
    if (code().isEmpty() || !pin.equals(candidate)) {
      failures.addLast(t);
      throw new Library.Failure(401, "Check the code on your phone or generate a new one.");
    }
    if (count() >= 12)
      throw new Library.Failure(409, "Session limit reached. Stop and restart sharing.");
    byte[] bytes = new byte[32];
    rng.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    sessions.put(token, t + 43_200_000);
    pin = "";
    return token;
  }

  synchronized boolean valid(String token) {
    return sessions.containsKey(token) && sessions.get(token) > now();
  }

  synchronized void revoke(String token) {
    sessions.remove(token);
  }

  synchronized void clear() {
    sessions.clear();
    pin = "";
  }
}
