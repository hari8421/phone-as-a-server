package dev.homeos;

import java.net.*;
import java.util.Set;

/** Do not resolve user text as a hostname or accept a public interface. */
final class Route {
  static final String WIFI = "wifi", TAIL = "tail", VPN = "vpn";

  static InetAddress numeric(String text) {
    if (text == null || !text.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return null;
    String[] parts = text.split("\\.");
    byte[] bytes = new byte[4];
    for (int i = 0; i < 4; i++) {
      int value = Integer.parseInt(parts[i]);
      if (value > 255 || !Integer.toString(value).equals(parts[i])) return null;
      bytes[i] = (byte) value;
    }
    try {
      return InetAddress.getByAddress(bytes);
    } catch (UnknownHostException impossible) {
      return null;
    }
  }

  static boolean tail(InetAddress ip) {
    if (!(ip instanceof Inet4Address)) return false;
    byte[] b = ip.getAddress();
    return b[0] == 100 && (b[1] & 192) == 64;
  }

  static boolean private4(InetAddress ip) {
    return ip instanceof Inet4Address && ip.isSiteLocalAddress();
  }

  static boolean usable(String mode, boolean wifi, boolean vpn, InetAddress ip) {
    return switch (mode) {
      case WIFI -> wifi && !vpn && private4(ip);
      case TAIL -> vpn && tail(ip);
      case VPN -> vpn && private4(ip);
      default -> false;
    };
  }

  static boolean peer(String mode, InetAddress ip, boolean subnet, String only) {
    return switch (mode) {
      case WIFI -> private4(ip) && subnet;
      case TAIL -> tail(ip);
      case VPN -> private4(ip) && ip.equals(numeric(only));
      default -> false;
    };
  }

  static String validate(String mode, String peer) throws Library.Failure {
    if (!Set.of(WIFI, TAIL, VPN).contains(mode))
      throw new Library.Failure(400, "Choose a connection mode.");
    if (mode.equals(VPN) && !private4(numeric(peer)))
      throw new Library.Failure(400, "Enter the other device’s private VPN IPv4 address.");
    return mode;
  }
}
