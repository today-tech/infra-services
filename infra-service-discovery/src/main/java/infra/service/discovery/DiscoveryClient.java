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

package infra.service.discovery;

import java.util.List;

import infra.core.Ordered;
import infra.lang.Descriptive;
import infra.service.core.ServiceInstance;

/**
 * Client for listing services and looking up {@linkplain ServiceInstance service
 * instances} by service ID.
 * <p>Implementations may read from local configuration or query a remote
 * service registry. Remote lookups may block the calling thread.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @see CompositeDiscoveryClient
 * @since 1.0
 */
public interface DiscoveryClient extends Descriptive, Ordered {

  /**
   * Default order for discovery clients ({@value}).
   */
  int DEFAULT_ORDER = 0;

  /**
   * Describe this client for use in diagnostics.
   *
   * @return a human-readable description of the implementation
   */
  @Override
  String getDescription();

  /**
   * Look up instances of the specified service.
   *
   * @param serviceId the {@linkplain ServiceInstance#getServiceId() service ID} to look up
   * @return the matching instances, or an empty list if none are found
   */
  List<ServiceInstance> getInstances(String serviceId);

  /**
   * List all services known to this client.
   * <p>For a listed service ID, {@link #getInstances(String)} may still
   * return an empty list.
   *
   * @return the service IDs, or an empty list if no services are known
   */
  List<String> getServices();

  /**
   * Check whether this client can perform a discovery operation.
   * <p>The probe succeeds if it returns normally, even when no services are
   * known. It does not check the health of individual service instances.
   * <p>The default implementation calls {@link #getServices()}. Implementations
   * may override this method to perform a less expensive check.
   */
  default void probe() {
    getServices();
  }

  /**
   * Return the order of this client relative to other discovery clients.
   * <p>Lower values indicate higher precedence.
   *
   * @return the order value, defaulting to {@link #DEFAULT_ORDER}
   */
  @Override
  default int getOrder() {
    return DEFAULT_ORDER;
  }

}
