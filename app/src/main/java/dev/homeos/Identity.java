package dev.homeos;

import android.security.keystore.*;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

final class Identity {
  private static final String ALIAS = "HomeOS-HTTPS";
  final SSLContext context;
  final String fingerprint;

  Identity() throws Exception {
    KeyStore store = KeyStore.getInstance("AndroidKeyStore");
    store.load(null);
    if (!store.containsAlias(ALIAS)) {
      KeyPairGenerator gen =
          KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
      gen.initialize(
          new KeyGenParameterSpec.Builder(
                  ALIAS, KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
              .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
              .setDigests(
                  KeyProperties.DIGEST_NONE,
                  KeyProperties.DIGEST_SHA256,
                  KeyProperties.DIGEST_SHA384,
                  KeyProperties.DIGEST_SHA512)
              .setCertificateSubject(new X500Principal("CN=HomeOS"))
              .setCertificateSerialNumber(
                  new BigInteger(120, new SecureRandom()).add(BigInteger.ONE))
              .setCertificateNotBefore(new Date(System.currentTimeMillis() - 86400000L))
              .setCertificateNotAfter(new Date(System.currentTimeMillis() + 5 * 365L * 86400000L))
              .build());
      gen.generateKeyPair();
    }
    X509Certificate cert = (X509Certificate) store.getCertificate(ALIAS);
    byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
    StringJoiner s = new StringJoiner(":");
    for (byte b : digest) s.add(String.format(Locale.ROOT, "%02X", b));
    fingerprint = s.toString();
    KeyManagerFactory factory =
        KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    factory.init(store, null);
    context = SSLContext.getInstance("TLS");
    context.init(factory.getKeyManagers(), null, null);
  }
}
