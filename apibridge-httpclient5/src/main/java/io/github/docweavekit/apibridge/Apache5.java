package io.github.docweavekit.apibridge;

import java.io.*;
import java.util.*;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.*;
import org.apache.hc.client5.http.impl.classic.*;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.http.*;
import org.apache.hc.core5.http.io.entity.InputStreamEntity;
import org.apache.hc.core5.util.Timeout;

public final class Apache5 {
  private Apache5() {}

  public static HttpTransport.Factory factory() {
    return (tls, connect) -> {
      CloseableHttpClient client =
          HttpClients.custom()
              .setConnectionManager(
                  PoolingHttpClientConnectionManagerBuilder.create()
                      .setTlsSocketStrategy(
                          ClientTlsStrategyBuilder.create().setSslContext(tls).buildClassic())
                      .setDefaultConnectionConfig(
                          ConnectionConfig.custom()
                              .setConnectTimeout(Timeout.ofMilliseconds(connect))
                              .build())
                      .build())
              .disableAutomaticRetries()
              .disableRedirectHandling()
              .disableCookieManagement()
              .disableAuthCaching()
              .build();
      return new HttpTransport() {
        public Response execute(WireRequest r) throws IOException {
          HttpUriRequestBase req = new HttpUriRequestBase(r.method, r.uri);
          req.setConfig(
              RequestConfig.custom()
                  .setAuthenticationEnabled(false)
                  .setResponseTimeout(Timeout.ofMilliseconds(r.readMillis))
                  .setConnectionRequestTimeout(Timeout.ofMilliseconds(r.poolMillis))
                  .build());
          r.headers.forEach(req::setHeader);
          if (r.body != null) req.setEntity(new InputStreamEntity(r.body, r.length, null));
          ClassicHttpResponse res = client.executeOpen(null, req, null);
          try {
            Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Header h : res.getHeaders())
              headers.computeIfAbsent(h.getName(), k -> new ArrayList<>()).add(h.getValue());
            return new Response(
                res.getCode(),
                headers,
                res.getEntity() == null ? null : res.getEntity().getContent(),
                res);
          } catch (IOException | RuntimeException e) {
            res.close();
            throw e;
          }
        }

        public void close() throws IOException {
          client.close();
        }
      };
    };
  }
}
