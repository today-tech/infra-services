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

package infra.service.etcd;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import infra.context.properties.ConfigurationProperties;
import infra.context.properties.bind.Bindable;
import infra.context.properties.bind.Binder;
import infra.core.env.ConfigurableEnvironment;

/**
 * Shared connection and key space defaults for etcd adapters.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/27
 */
@ConfigurationProperties(prefix = "infra.service.etcd")
public class EtcdProperties {

  /**
   * Client endpoints of a single etcd cluster, all using HTTP or all using HTTPS.
   */
  private List<URI> endpoints = List.of(URI.create("http://127.0.0.1:2379"));

  /**
   * Key prefix followed by a service ID and an instance ID.
   */
  private String prefix = "/infra/services/";

  /**
   * Maximum wait for a single etcd operation.
   */
  private Duration timeout = Duration.ofSeconds(3);

  private @Nullable String username;

  private @Nullable String password;

  /**
   * Apply the shared defaults before binding the adapter's own properties.
   */
  public static <T extends EtcdProperties> T withDefaults(T properties, ConfigurableEnvironment environment) {
    Binder.get(environment).bind("infra.service.etcd", Bindable.of(EtcdProperties.class).withExistingValue(properties));
    return properties;
  }

  public List<URI> getEndpoints() {
    return endpoints;
  }

  public void setEndpoints(List<URI> endpoints) {
    this.endpoints = endpoints;
  }

  public String getPrefix() {
    return prefix;
  }

  public void setPrefix(String prefix) {
    this.prefix = prefix;
  }

  public Duration getTimeout() {
    return timeout;
  }

  public void setTimeout(Duration timeout) {
    this.timeout = timeout;
  }

  public @Nullable String getUsername() {
    return username;
  }

  public void setUsername(@Nullable String username) {
    this.username = username;
  }

  public @Nullable String getPassword() {
    return password;
  }

  public void setPassword(@Nullable String password) {
    this.password = password;
  }

}
