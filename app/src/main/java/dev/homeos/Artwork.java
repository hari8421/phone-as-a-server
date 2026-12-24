package dev.homeos;

import static dev.homeos.Library.*;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.util.LruCache;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.Semaphore;

/** Derive artwork on demand. Never persist thumbnails from private folders to external storage. */
final class Artwork {
  private final Home home;
  private final Semaphore slots = new Semaphore(2, true);
  private final LruCache<String, byte[]> cache =
      new LruCache<>(10 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, byte[] bytes) {
          return bytes.length + 120;
        }
      };

  Artwork(Home home) {
    this.home = home;
  }

  byte[] get(Item item, boolean large) throws Exception {
    String key = item.id + ":" + item.modified + ":" + item.size + ":" + large;
    byte[] data = cache.get(key);
    if (data == null) {
      if (home.health.hot()) throw new Failure(503, "Preview paused while hot.");
      slots.acquire();
      try {
        data = cache.get(key);
        if (data == null) {
          try {
            data = make(item, large);
          } catch (IOException | RuntimeException unavailable) {
            data = new byte[0];
          }
          cache.put(key, data);
        }
      } finally {
        slots.release();
      }
    }
    if (data.length == 0) throw new Failure(404, "No artwork.");
    return data;
  }

  private Bitmap decode(ImageDecoder.Source input, int limit) throws IOException {
    return ImageDecoder.decodeBitmap(
        input,
        (decoder, info, source) -> {
          decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
          int w = info.getSize().getWidth(), h = info.getSize().getHeight();
          float ratio = Math.min(1f, (float) limit / Math.max(w, h));
          decoder.setTargetSize(
              Math.max(1, Math.round(w * ratio)), Math.max(1, Math.round(h * ratio)));
        });
  }

  private byte[] make(Item item, boolean large) throws IOException {
    Bitmap bitmap;
    Uri uri = home.folder.document(item);
    if (item.kind.equals("images")) {
      bitmap =
          decode(ImageDecoder.createSource(home.getContentResolver(), uri), large ? 2560 : 432);
    } else
      try (MediaMetadataRetriever retriever = new MediaMetadataRetriever()) {
        retriever.setDataSource(home, uri);
        if (item.kind.equals("movies")) {
          bitmap =
              retriever.getScaledFrameAtTime(
                  -1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 450);
        } else {
          byte[] picture = retriever.getEmbeddedPicture();
          if (picture == null || picture.length > 8 * 1024 * 1024) return new byte[0];
          bitmap = decode(ImageDecoder.createSource(ByteBuffer.wrap(picture)), 640);
        }
      }
    if (bitmap == null) return new byte[0];
    try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      if (!bitmap.compress(Bitmap.CompressFormat.JPEG, large ? 93 : 85, output)) return new byte[0];
      return output.toByteArray();
    } finally {
      bitmap.recycle();
    }
  }
}
