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

import infra.service.core.ServiceInstance;
import infra.util.CollectionUtils;
import infra.util.concurrent.Future;

/**
 * Delegates to discovery clients in order, waiting for each result before
 * starting the next lookup. Instance lookups stop at the first non-empty list.
 * Service IDs are collected in encounter order without duplicates. A failure
 * stops the operation and is propagated to the caller.
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @see AggregatingDiscoveryClient
 * @since 1.0 2025/8/8 14:21
 */
public class CompositeDiscoveryClient extends AbstractCompositeDiscoveryClient {

  /**
   * Create a client that tries the given sources in order until one returns instances.
   *
   * @param discoveryClients the non-empty list of clients in precedence order
   */
  public CompositeDiscoveryClient(List<? extends DiscoveryClient> discoveryClients) {
    super(discoveryClients);
  }

  @Override
  public String getDescription() {
    return "Composite Discovery Client";
  }

  @Override
  public List<ServiceInstance> getInstances(String serviceId) {
    for (DiscoveryClient client : discoveryClients) {
      List<ServiceInstance> instances = client.getInstances(serviceId);
      if (CollectionUtils.isNotEmpty(instances)) {
        return instances;
      }
    }
    return List.of();
  }

  @Override
  public Future<List<ServiceInstance>> instances(String serviceId) {
    return instances(serviceId, 0);
  }

  private Future<List<ServiceInstance>> instances(String serviceId, int index) {
    if (index == discoveryClients.size()) {
      return Future.ok(List.of());
    }
    return discoveryClients.get(index).instances(serviceId).flatMap(matches ->
            CollectionUtils.isNotEmpty(matches) ? Future.ok(matches) : instances(serviceId, index + 1));
  }

}
