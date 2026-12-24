package dev.homeos;

import static dev.homeos.Library.*;

import java.util.Locale;
import java.util.Set;

/** Shared media-selection and resume rules. All time values here are milliseconds. */
final class Playback {
  static Item movie(Catalog catalog, String id) throws Failure {
    Item file = catalog.get(id);
    if (!file.kind.equals("movies")) throw new Failure(400, "Select a movie.");
    if (file.size == 0) throw new Failure(400, "The movie file is empty.");
    return file;
  }

  static Item caption(Catalog catalog, Item movie) {
    String base = movie.name.substring(0, movie.name.lastIndexOf('.') + 1);
    Item fallback = null;
    for (Item f : catalog.items.values()) {
      if (!movie.directory.equals(f.directory) || f.size <= 0 || f.size > 2L * 1024 * 1024)
        continue;
      if (f.name.equalsIgnoreCase(base + "vtt")) return f;
      if (f.name.equalsIgnoreCase(base + "srt")) fallback = f;
    }
    return fallback;
  }

  static boolean hasPreview(Item item, boolean large) {
    return item.kind.equals("images") || (!large && Set.of("music", "movies").contains(item.kind));
  }

  static long seek(long requested, long length) {
    return Math.max(0, Math.min(requested, Math.max(0, length - 1)));
  }

  static long resume(long requested, long length) {
    return requested > 0 && requested < length - 2000 ? requested : 0;
  }

  static String time(long ms) {
    long seconds = Math.max(0, ms) / 1000;
    return String.format(
        Locale.ROOT,
        seconds >= 3600 ? "%3$d:%1$02d:%2$02d" : "%1$d:%2$02d",
        seconds / 60 % 60,
        seconds % 60,
        seconds / 3600);
  }
}
