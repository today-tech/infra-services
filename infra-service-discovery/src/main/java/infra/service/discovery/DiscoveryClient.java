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
import infra.util.concurrent.Future;

/**
 * Client for listing services and looking up {@linkplain ServiceInstance service
 * instances} by service ID.
 * <p>{@link #getInstances(String)}, {@link #getServices()} and {@link #probeNow()}
 * may block the calling thread when querying a remote registry.
 * <p>{@link #instances(String)}, {@link #services()} and {@link #probe()} start
 * one operation per call. Observing the returned future does not repeat the
 * operation. Local results may be available immediately. Cancellation requests
 * that the implementation stop any outstanding work on a best-effort basis.
 * <p>The default asynchronous methods submit their synchronous counterparts
 * to {@link Future#defaultScheduler}. Remote clients should override them to
 * use native asynchronous I/O or a dedicated executor for blocking calls.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @see CompositeDiscoveryClient
 * @see AggregatingDiscoveryClient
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
   * Start an asynchronous lookup of the specified service's instances.
   *
   * @param serviceId the service ID to look up
   * @return a future with the matching instances, or an empty list if none are found
   * @see #getInstances(String)
   */
  default Future<List<ServiceInstance>> instances(String serviceId) {
    return Future.run(() -> getInstances(serviceId));
  }

  /**
   * List all services known to this client.
   * <p>For a listed service ID, {@link #getInstances(String)} may still
   * return an empty list.
   *
   * @return the service IDs, or an empty list if no services are known
   */
  List<String> getServices();

  /**
   * Start an asynchronous lookup of all known service IDs.
   *
   * @return a future with the service IDs, or an empty list if no services are known
   * @see #getServices()
   */
  default Future<List<String>> services() {
    return Future.run(this::getServices);
  }

  /**
   * Check whether this client can perform a discovery operation.
   * <p>The probe succeeds if it returns normally, even when no services are
   * known. It does not check the health of individual service instances.
   * <p>The default implementation calls {@link #getServices()}. Implementations
   * may override this method to perform a less expensive check.
   */
  default void probeNow() {
    getServices();
  }

  /**
   * Asynchronously check whether this client can perform a discovery operation.
   * The default implementation delegates to {@link #probeNow()}.
   *
   * @return a future that completes successfully when the probe succeeds,
   * even if no services are known
   */
  default Future<Void> probe() {
    return Future.run(this::probeNow);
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
