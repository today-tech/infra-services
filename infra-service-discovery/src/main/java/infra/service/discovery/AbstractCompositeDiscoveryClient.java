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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Function;

import infra.util.Assert;
import infra.util.concurrent.Future;

/**
 * Shared service enumeration and probing for an ordered group of clients.
 * Subclasses decide how to look up instances of a single service.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
abstract class AbstractCompositeDiscoveryClient implements DiscoveryClient {

  final List<DiscoveryClient> discoveryClients;

  AbstractCompositeDiscoveryClient(List<? extends DiscoveryClient> discoveryClients) {
    Assert.notEmpty(discoveryClients, "discoveryClients must not be empty");
    this.discoveryClients = List.copyOf(discoveryClients);
  }

  /**
   * Return the immutable list of delegates in the order supplied at construction.
   */
  public List<DiscoveryClient> getDiscoveryClients() {
    return discoveryClients;
  }

  @Override
  public List<String> getServices() {
    var services = new LinkedHashSet<String>();
    for (DiscoveryClient client : discoveryClients) {
      List<String> ids = client.getServices();
      if (ids != null) {
        services.addAll(ids);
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

}
