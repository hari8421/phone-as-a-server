package dev.homeos;

import static dev.homeos.Library.Failure;

import java.util.Locale;

final class Names {
  static final String PART = "HomeOS-part-", TRASH = "HomeOS-trash-";

  static boolean reserved(String file) {
    return file.toLowerCase(Locale.ROOT).startsWith("homeos-");
  }

  static String valid(String file) throws Failure {
    if (file == null
        || file.isBlank()
        || !file.equals(file.trim())
        || file.startsWith(".")
        || reserved(file)
        || file.length() > 180
        || file.matches("(?s).*[\\\\/:\\p{Cntrl}].*"))
      throw new Failure(
          400, "Use a plain file name up to 180 characters without a HomeOS- prefix.");
    return file;
  }

  static boolean photo(String name) {
    return name.toLowerCase(Locale.ROOT).matches(".+\\.(jpg|jpeg|png|webp|heic|heif|avif|dng)");
  }
}
