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

package infra.service.registration.etcd;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import infra.format.annotation.DurationUnit;
import infra.service.etcd.EtcdProperties;

/**
 * Properties for publishing local instances to etcd v3.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
public class EtcdRegistrationProperties extends EtcdProperties {

  private boolean enabled;

  /**
   * Requested lease lifetime in whole seconds.
   */
  @DurationUnit(ChronoUnit.SECONDS)
  private Duration leaseTtl = Duration.ofSeconds(15);

  /**
   * Unique instance ID within each service. Defaults to host:port:serviceId.
   */
  private @Nullable String instanceId;

  /**
   * Address visible to consumers. Defaults to the bound address or a local IP.
   */
  private @Nullable String host;

  /**
   * Optional externally mapped port. Defaults to the actual bound port.
   */
  private @Nullable Integer port;

  private boolean secure;

  private final Map<String, String> metadata = new LinkedHashMap<>();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public Duration getLeaseTtl() {
    return leaseTtl;
  }

  public void setLeaseTtl(Duration leaseTtl) {
    this.leaseTtl = leaseTtl;
  }

  public @Nullable String getInstanceId() {
    return instanceId;
  }

  public void setInstanceId(@Nullable String instanceId) {
    this.instanceId = instanceId;
  }

  public @Nullable String getHost() {
    return host;
  }

  public void setHost(@Nullable String host) {
    this.host = host;
  }

  public @Nullable Integer getPort() {
    return port;
  }

  public void setPort(@Nullable Integer port) {
    this.port = port;
  }

  public boolean isSecure() {
    return secure;
  }

  public void setSecure(boolean secure) {
    this.secure = secure;
  }

  public Map<String, String> getMetadata() {
    return metadata;
  }

}
