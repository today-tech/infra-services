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

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import infra.service.core.ServiceInstance;
import infra.util.concurrent.Future;

/**
 * Combines instances of a service across all supplied discovery clients.
 * Results follow client order and then each client's instance order. For a
 * given host (case-insensitive) and port, the first instance wins, including
 * its ID, security flag and metadata. Host names are never resolved.
 * <p>Synchronous lookups run in sequence on the caller's thread. Asynchronous
 * lookups start without waiting for earlier results and merge only after all
 * clients succeed. Failure or cancellation discards partial results and
 * requests cancellation of outstanding lookups.
 * <p>Service enumeration and probing visit clients in order and stop on failure.
 * Service IDs are returned once in encounter order.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @see CompositeDiscoveryClient
 * @since 1.0 2026/12/28
 */
public class AggregatingDiscoveryClient extends AbstractCompositeDiscoveryClient {

  /**
   * Create a client with a fixed list of discovery sources.
   *
   * @param discoveryClients the non-empty list of clients in precedence order
   */
  public AggregatingDiscoveryClient(List<? extends DiscoveryClient> discoveryClients) {
    super(discoveryClients);
  }

  @Override
  public String getDescription() {
    return "Aggregating Discovery Client";
  }

  @Override
  public List<ServiceInstance> getInstances(String serviceId) {
    return merge(discoveryClients.stream().map(client -> client.getInstances(serviceId)).toList());
  }

  @Override
  public Future<List<ServiceInstance>> instances(String serviceId) {
    var lookups = new ArrayList<Future<List<ServiceInstance>>>(discoveryClients.size());
    try {
      for (DiscoveryClient client : discoveryClients) {
        lookups.add(client.instances(serviceId));
      }
    }
    catch (RuntimeException ex) {
      // A client can reject the request before returning a future.
      for (var lookup : lookups) {
        lookup.cancel(true);
      }
      return Future.failed(ex);
    }
    return Future.combine(lookups).<List<ServiceInstance>>asList().map(AggregatingDiscoveryClient::merge);
  }

  private static List<ServiceInstance> merge(List<List<ServiceInstance>> results) {
    var instances = new LinkedHashMap<InetSocketAddress, ServiceInstance>();
    for (List<ServiceInstance> result : results) {
      for (ServiceInstance instance : result) {
        var address = InetSocketAddress.createUnresolved(instance.getHost(), instance.getPort());
        instances.putIfAbsent(address, instance);
      }
    }
    return new ArrayList<>(instances.values());
  }

}
