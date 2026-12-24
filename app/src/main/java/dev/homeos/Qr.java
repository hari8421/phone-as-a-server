package dev.homeos;

import android.graphics.Bitmap;
import android.util.Base64;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.ByteArrayOutputStream;

final class Qr {
  static String image(String address) throws Exception {
    BitMatrix grid = new QRCodeWriter().encode(address, BarcodeFormat.QR_CODE, 420, 420);
    int w = grid.getWidth(), h = grid.getHeight();
    int[] rgb = new int[w * h];
    for (int y = 0; y < h; y++)
      for (int x = 0; x < w; x++) rgb[y * w + x] = grid.get(x, y) ? 0xff10241e : 0xffffffff;
    Bitmap image = Bitmap.createBitmap(rgb, w, h, Bitmap.Config.ARGB_8888);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    image.compress(Bitmap.CompressFormat.PNG, 100, out);
    image.recycle();
    return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
  }
}
