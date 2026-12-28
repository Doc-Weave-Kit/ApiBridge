package io.github.docweavekit.apibridge.archive;

import static org.junit.Assert.*;

import java.time.Duration;
import org.junit.Test;

public class ContractTest {
  @Test
  public void independentLimits() {
    ExtractLimits.Builder b = ExtractLimits.builder();
    ExtractLimits x = b.build();
    assertEquals(20L << 30, x.maxOutputBytes);
    assertEquals(50L << 30, x.maxDecodedBytes);
    assertEquals(50L << 30, x.maxWorkingBytes);
    assertEquals(Long.MAX_VALUE, b.maxOutputBytes(Long.MAX_VALUE).build().maxOutputBytes);
    assertEquals(20L << 30, x.maxOutputBytes);
    assertThrows(IllegalArgumentException.class, () -> b.maxOutputBytes(0).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> ExtractLimits.builder().timeout(Duration.ZERO).build());
    assertThrows(
        IllegalArgumentException.class, () -> ExtractLimits.builder().maxDepth(65).build());
  }
}
