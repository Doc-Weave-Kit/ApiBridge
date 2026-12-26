package io.github.docweavekit.apibridge;


final class TransportConfig {
  HttpTransport.Factory factory;
  HttpTransport borrowed;
  Tls tls;

  TransportLease open(int connectMillis) {
    if ((factory == null) == (borrowed == null))
      throw new IllegalArgumentException("Configure exactly one transport");
    if (borrowed != null) {
      if (tls != null) throw new IllegalArgumentException("Borrowed transport owns TLS");
      return new TransportLease(borrowed, false);
    }
    return new TransportLease(
        factory.create((tls == null ? Tls.tls() : tls).build(), connectMillis), true);
  }
}
