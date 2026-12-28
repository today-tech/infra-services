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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Function;

import infra.service.core.ServiceInstance;
import infra.util.Assert;
import infra.util.CollectionUtils;
import infra.util.concurrent.Future;

/**
 * Delegates to discovery clients in order, waiting for each result before
 * starting the next lookup. Instance lookups stop at the first non-empty list.
 * Service IDs are collected in encounter order without duplicates. A failure
 * stops the operation and is propagated to the caller.
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/8 14:21
 */
public class CompositeDiscoveryClient implements DiscoveryClient {

  private final List<DiscoveryClient> discoveryClients;

  public CompositeDiscoveryClient(List<DiscoveryClient> discoveryClients) {
    Assert.notEmpty(discoveryClients, "discoveryClients must not be empty");
    this.discoveryClients = discoveryClients;
  }

  @Override
  public String getDescription() {
    return "Composite Discovery Client";
  }

  @Override
  public List<ServiceInstance> getInstances(String serviceId) {
    if (this.discoveryClients != null) {
      for (DiscoveryClient discoveryClient : this.discoveryClients) {
        List<ServiceInstance> instances = discoveryClient.getInstances(serviceId);
        if (CollectionUtils.isNotEmpty(instances)) {
          return instances;
        }
      }
    }
    return Collections.emptyList();
  }

  @Override
  public Future<List<ServiceInstance>> instances(String serviceId) {
    return instances(serviceId, 0);
  }

  private Future<List<ServiceInstance>> instances(String serviceId, int index) {
    if (index == discoveryClients.size()) {
      return Future.ok(Collections.emptyList());
    }
    return discoveryClients.get(index).instances(serviceId).flatMap(matches ->
            CollectionUtils.isNotEmpty(matches) ? Future.ok(matches) : instances(serviceId, index + 1));
  }

  @Override
  public List<String> getServices() {
    LinkedHashSet<String> services = new LinkedHashSet<>();
    if (this.discoveryClients != null) {
      for (DiscoveryClient discoveryClient : this.discoveryClients) {
        List<String> serviceForClient = discoveryClient.getServices();
        if (serviceForClient != null) {
          services.addAll(serviceForClient);
        }
      }
    }
    return new ArrayList<>(services);
  }

  @Override
  public Future<List<String>> services() {
    var services = new LinkedHashSet<String>();
    return forEachClient(client -> client.services().mapNull(ids -> {
      if (ids != null) {
        services.addAll(ids);
      }
    })).map(ignored -> new ArrayList<>(services));
  }

  @Override
  public void probeNow() {
    for (DiscoveryClient client : discoveryClients) {
      client.probeNow();
    }
  }

  @Override
  public Future<Void> probe() {
    return forEachClient(DiscoveryClient::probe);
  }

  private Future<Void> forEachClient(Function<DiscoveryClient, Future<Void>> operation) {
    Future<Void> result = Future.ok();
    for (DiscoveryClient client : discoveryClients) {
      result = result.flatMap(() -> operation.apply(client));
    }
    return result;
  }

  public List<DiscoveryClient> getDiscoveryClients() {
    return discoveryClients;
  }

}
