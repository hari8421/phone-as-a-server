package dev.homeos;

import android.content.Context;
import android.net.*;
import java.net.*;

final class Lan {
  final Network network;
  final InetAddress address;
  final IpPrefix prefix;
  final String mode, peer;

  Lan(Network n, LinkAddress a, String mode, String peer) {
    network = n;
    address = a.getAddress();
    prefix = new IpPrefix(address, a.getPrefixLength());
    this.mode = mode;
    this.peer = peer;
  }

  // Device webhooks are still limited to local Wi-Fi.
  static Lan current(Context ctx) {
    return current(ctx, Route.WIFI, "");
  }

  static Lan current(Context ctx, String mode, String peer) {
    ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
    Network n = cm.getActiveNetwork();
    if (n == null) return null;
    NetworkCapabilities caps = cm.getNetworkCapabilities(n);
    LinkProperties links = cm.getLinkProperties(n);
    if (caps == null || links == null) return null;
    for (LinkAddress a : links.getLinkAddresses()) {
      if (Route.usable(
              mode,
              caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
              caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
              a.getAddress())
          && (!Route.WIFI.equals(mode) || a.getPrefixLength() >= 8))
        return new Lan(n, a, mode, peer);
    }
    return null;
  }

  boolean permits(InetAddress ip) {
    return Route.peer(mode, ip, prefix.contains(ip), peer);
  }

  boolean matches(Lan other) {
    return other != null
        && network.equals(other.network)
        && address.equals(other.address)
        && prefix.equals(other.prefix)
        && mode.equals(other.mode)
        && peer.equals(other.peer);
  }

  boolean stillActive(Context ctx) {
    return matches(current(ctx, mode, peer));
  }
}
