package io.github.docweavekit.apibridge;

import java.io.*;
import java.util.*;
import org.apache.http.*;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.*;
import org.apache.http.entity.InputStreamEntity;
import org.apache.http.impl.client.*;

public final class Apache4 {
  private Apache4() {}

  public static HttpTransport.Factory factory() {
    return (tls, connect) -> {
      CloseableHttpClient client =
          HttpClients.custom()
              .setSSLContext(tls)
              .disableAutomaticRetries()
              .disableRedirectHandling()
              .disableCookieManagement()
              .disableAuthCaching()
              .build();
      return new HttpTransport() {
        public Response execute(WireRequest r) throws IOException {
          RequestBuilder b =
              RequestBuilder.create(r.method)
                  .setUri(r.uri)
                  .setConfig(
                      RequestConfig.custom()
                          .setAuthenticationEnabled(false)
                          .setConnectTimeout(r.connectMillis)
                          .setSocketTimeout(r.readMillis)
                          .setConnectionRequestTimeout(r.poolMillis)
                          .build());
          r.headers.forEach(b::setHeader);
          if (r.body != null) b.setEntity(new InputStreamEntity(r.body, r.length));
          CloseableHttpResponse res = client.execute(b.build());
          try {
            Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Header h : res.getAllHeaders())
              headers.computeIfAbsent(h.getName(), k -> new ArrayList<>()).add(h.getValue());
            return new Response(
                res.getStatusLine().getStatusCode(),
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
