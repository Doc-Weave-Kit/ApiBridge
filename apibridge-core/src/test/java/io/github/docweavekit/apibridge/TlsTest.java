package io.github.docweavekit.apibridge;

import static org.junit.Assert.*;

import java.io.*;
import javax.net.ssl.SSLContext;
import org.junit.Test;

public class TlsTest {
  @Test
  public void isolation() throws Exception {
    SSLContext before = SSLContext.getDefault();
    assertNotSame(Tls.tls().build(), Tls.tls().build());
    assertSame(before, SSLContext.getDefault());
    assertThrows(IllegalArgumentException.class, () -> Tls.tls().customOnly().build());
    assertThrows(
        IllegalArgumentException.class,
        () -> Tls.tls().trustCertificate(new ByteArrayInputStream(new byte[0])));
    assertThrows(
        IllegalArgumentException.class, () -> Tls.tls().sslContext(before).customOnly().build());
  }
}
