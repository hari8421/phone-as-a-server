package dev.homeos;

import android.content.Context;
import android.net.*;
import java.net.*;

/** Only accept traffic from the current private Wi-Fi IPv4 subnet. */
final class Lan {
  final Network network;
  final InetAddress address;
  final IpPrefix prefix;

  Lan(Network n, LinkAddress a) {
    network = n;
    address = a.getAddress();
    prefix = new IpPrefix(address, a.getPrefixLength());
  }

  static Lan current(Context ctx) {
    ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
    Network n = cm.getActiveNetwork();
    if (n == null) return null;
    NetworkCapabilities caps = cm.getNetworkCapabilities(n);
    LinkProperties links = cm.getLinkProperties(n);
    if (caps == null
        || links == null
        || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null;
    for (LinkAddress a : links.getLinkAddresses()) {
      if (a.getAddress() instanceof Inet4Address
          && a.getAddress().isSiteLocalAddress()
          && a.getPrefixLength() >= 8) return new Lan(n, a);
    }
    return null;
  }

  boolean permits(InetAddress ip) {
    return ip.isSiteLocalAddress() && prefix.contains(ip);
  }

  boolean matches(Lan other) {
    return other != null
        && network.equals(other.network)
        && address.equals(other.address)
        && prefix.equals(other.prefix);
  }
}
