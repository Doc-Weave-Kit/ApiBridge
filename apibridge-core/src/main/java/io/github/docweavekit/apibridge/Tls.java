package io.github.docweavekit.apibridge;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.function.Supplier;
import javax.net.ssl.*;

/** Per-client trust material. Configure before building the client. */
public final class Tls {
  private final List<KeyStore> stores = new ArrayList<>();
  private boolean customOnly;
  private final Set<String> pins = new HashSet<>();

  /** Base64 SHA-256 digests of permitted leaf public keys. Supply old and new during rotation. */
  public Tls pinSpki(String... hashes) {
    if (hashes.length == 0) throw invalid(null);
    for (String hash : hashes) {
      byte[] digest = Base64.getDecoder().decode(hash);
      if (digest.length != 32) throw invalid(null);
      pins.add(Base64.getEncoder().encodeToString(digest));
    }
    return this;
  }

  private SSLContext supplied;

  public static Tls tls() {
    return new Tls();
  }

  public Tls customOnly() {
    customOnly = true;
    return this;
  }

  public Tls sslContext(SSLContext context) {
    supplied = Objects.requireNonNull(context);
    return this;
  }

  public Tls trustStore(KeyStore store) {
    stores.add(Objects.requireNonNull(store));
    return this;
  }

  public Tls trustStore(Path path, String type, Supplier<char[]> password) {
    try (InputStream in = Files.newInputStream(path)) {
      KeyStore store = KeyStore.getInstance(type);
      char[] secret = Objects.requireNonNull(password.get()).clone();
      try {
        store.load(in, secret);
      } finally {
        Arrays.fill(secret, '\0');
      }
      return trustStore(store);
    } catch (GeneralSecurityException | IOException e) {
      throw invalid(e);
    }
  }

  public Tls trustCertificate(Path path) {
    try (InputStream in = Files.newInputStream(path)) {
      return trustCertificate(in);
    } catch (IOException e) {
      throw invalid(e);
    }
  }

  public Tls trustCertificates(Path... paths) {
    if (paths.length == 0) throw invalid(null);
    for (Path path : paths) trustCertificate(path);
    return this;
  }

  public Tls trustCertificate(InputStream stream) {
    try {
      KeyStore store = KeyStore.getInstance("JKS");
      store.load(null, null);
      int i = 0;
      for (java.security.cert.Certificate cert :
          CertificateFactory.getInstance("X.509").generateCertificates(stream))
        store.setCertificateEntry("anchor-" + i++, cert);
      if (i == 0) throw invalid(null);
      return trustStore(store);
    } catch (GeneralSecurityException | IOException e) {
      throw invalid(e);
    }
  }

  private static IllegalArgumentException invalid(Exception cause) {
    return new IllegalArgumentException("Invalid TLS trust configuration", cause);
  }

  private static X509TrustManager manager(KeyStore store) throws GeneralSecurityException {
    TrustManagerFactory factory =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    factory.init(store);
    for (TrustManager tm : factory.getTrustManagers())
      if (tm instanceof X509TrustManager) {
        X509TrustManager m = (X509TrustManager) tm;
        if (store != null && m.getAcceptedIssuers().length == 0) throw invalid(null);
        return m;
      }
    throw invalid(null);
  }

  public SSLContext build() {
    return build(null);
  }

  SSLContext build(String host) {
    if (supplied != null) {
      if (!pins.isEmpty() || customOnly || !stores.isEmpty()) throw invalid(null);
      return supplied;
    }
    try {
      List<X509TrustManager> managers = new ArrayList<>();
      for (KeyStore store : stores) managers.add(manager(store));
      if (!customOnly) managers.add(manager(null));
      if (managers.isEmpty()) throw invalid(null);
      SSLContext context = SSLContext.getInstance("TLS");
      context.init(null, new TrustManager[] {new Anchors(managers, pins, host)}, null);
      return context;
    } catch (GeneralSecurityException e) {
      throw invalid(e);
    }
  }

  private static final class Anchors implements X509TrustManager {
    final List<X509TrustManager> managers;

    final Set<String> pins;

    final int sanType;

    Anchors(List<X509TrustManager> managers, Set<String> pins, String host) {
      sanType = host == null ? 0 : (host.contains(":") || host.matches("[0-9.]+") ? 7 : 2);
      this.pins = new HashSet<>(pins);
      this.managers = managers;
    }

    public void checkServerTrusted(X509Certificate[] chain, String type)
        throws CertificateException {
      chain[0].checkValidity();
      Collection<List<?>> sans = chain[0].getSubjectAlternativeNames();
      if (sans == null
          || sans.stream()
              .noneMatch(
                  s ->
                      sanType == 0
                          ? (s.get(0).equals(2) || s.get(0).equals(7))
                          : s.get(0).equals(sanType)))
        throw new CertificateException("DNS or IP SAN required");
      if (!pins.isEmpty()) {
        try {
          byte[] digest =
              MessageDigest.getInstance("SHA-256").digest(chain[0].getPublicKey().getEncoded());
          if (!pins.contains(Base64.getEncoder().encodeToString(digest)))
            throw new CertificateException("SPKI mismatch");
        } catch (NoSuchAlgorithmException e) {
          throw new CertificateException(e);
        }
      }
      CertificateException last = null;
      for (X509TrustManager m : managers) {
        try {
          m.checkServerTrusted(chain, type);
          return;
        } catch (CertificateException e) {
          last = e;
        }
      }
      throw new CertificateException("Untrusted peer", last);
    }

    public void checkClientTrusted(X509Certificate[] chain, String type)
        throws CertificateException {
      throw new CertificateException("Client use only");
    }

    public X509Certificate[] getAcceptedIssuers() {
      return managers.stream()
          .flatMap(m -> Arrays.stream(m.getAcceptedIssuers()))
          .toArray(X509Certificate[]::new);
    }
  }
}
