/*
 * Copyright 2021 - 2026 the TODAY authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package infra.service.etcd.config;

import java.net.URI;
import java.util.List;
import java.util.Objects;

import javax.net.ssl.SSLException;

import infra.context.annotation.Configuration;
import infra.context.condition.ConditionalOnMissingBean;
import infra.service.etcd.EtcdProperties;
import infra.stereotype.Component;
import infra.util.Assert;
import io.etcd.jetcd.ByteSequence;
import io.etcd.jetcd.Client;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.MethodDescriptor;
import io.grpc.netty.GrpcSslContexts;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Imported by enabled adapters to share one container-managed jetcd client.
 * An application-provided client takes precedence over connection settings.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/27
 */
@Configuration(proxyBeanMethods = false)
public final class EtcdClientConfiguration {

  @Component(destroyMethod = "close")
  @ConditionalOnMissingBean
  public static Client etcdClient(List<EtcdProperties> adapters) throws SSLException {
    EtcdProperties properties = adapters.get(0);
    for (EtcdProperties adapter : adapters) {
      Assert.isTrue(properties.getEndpoints().equals(adapter.getEndpoints())
                      && Objects.equals(properties.getUsername(), adapter.getUsername())
                      && Objects.equals(properties.getPassword(), adapter.getPassword())
                      && properties.getTimeout().equals(adapter.getTimeout()),
              "Configure shared etcd connection settings under infra.service.etcd");
    }
    var endpoints = properties.getEndpoints();
    Assert.notEmpty(endpoints, "At least one etcd endpoint is required");
    boolean secure = "https".equalsIgnoreCase(endpoints.get(0).getScheme());
    for (URI endpoint : endpoints) {
      Assert.isTrue((secure ? "https" : "http").equalsIgnoreCase(endpoint.getScheme())
                      && endpoint.getHost() != null && endpoint.getPort() != 0 && endpoint.getPort() <= 65535
                      && endpoint.getUserInfo() == null && endpoint.getQuery() == null && endpoint.getFragment() == null
                      && (endpoint.getPath().isEmpty() || endpoint.getPath().equals("/")),
              "Use etcd endpoint URLs with the same HTTP or HTTPS scheme and no credentials or path");
    }
    var timeout = properties.getTimeout();
    Assert.isTrue(timeout.toMillis() > 0, "etcd timeout must be at least 1ms");
    var builder = Client.builder().endpoints(endpoints).connectTimeout(timeout);
    // Cancelling jetcd's result future alone does not cancel its underlying gRPC call.
    builder.interceptor(new ClientInterceptor() {
      @Override
      public <T, R> ClientCall<T, R> interceptCall(MethodDescriptor<T, R> method, CallOptions options, Channel next) {
        if (method.getType() == MethodDescriptor.MethodType.UNARY && options.getDeadline() == null) {
          options = options.withDeadlineAfter(timeout);
        }
        return next.newCall(method, options);
      }
    });
    if (secure) {
      builder.sslContext(GrpcSslContexts.forClient().build());
    }
    String username = properties.getUsername();
    String password = properties.getPassword();
    if (username != null || password != null) {
      Assert.hasText(username, "etcd username is required with a password");
      Assert.hasText(password, "etcd password is required with a username");
      builder.user(ByteSequence.from(username, UTF_8)).password(ByteSequence.from(password, UTF_8));
    }
    return builder.build();
  }

}
