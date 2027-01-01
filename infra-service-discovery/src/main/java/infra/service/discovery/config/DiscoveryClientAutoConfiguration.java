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

package infra.service.discovery.config;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import infra.beans.factory.ObjectProvider;
import infra.service.discovery.AggregatingDiscoveryClient;
import infra.service.discovery.CompositeDiscoveryClient;
import infra.service.discovery.DiscoveryClient;
import infra.service.discovery.annotation.ConditionalOnDiscoveryEnabled;
import infra.service.discovery.simple.SimpleDiscoveryClient;
import infra.service.discovery.simple.SimpleDiscoveryProperties;
import infra.context.annotation.MissingBean;
import infra.context.annotation.Primary;
import infra.context.annotation.config.DisableDIAutoConfiguration;
import infra.context.properties.EnableConfigurationProperties;
import infra.stereotype.Component;

/**
 * Selects the primary discovery client from the ordered top-level clients.
 * Delegates of an explicitly configured {@link AggregatingDiscoveryClient} or
 * {@link CompositeDiscoveryClient} are only queried through their group.
 *
 * @author Biju Kunjummen
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 */
@DisableDIAutoConfiguration
@ConditionalOnDiscoveryEnabled
@EnableConfigurationProperties(SimpleDiscoveryProperties.class)
public class DiscoveryClientAutoConfiguration {

  @Primary
  @Component
  public static DiscoveryClient primaryDiscoveryClient(ObjectProvider<DiscoveryClient> discoveryClients) {
    var clients = discoveryClients.orderedList();
    Set<DiscoveryClient> nested = Collections.newSetFromMap(new IdentityHashMap<>());
    for (DiscoveryClient client : clients) {
      collectDelegates(client, nested);
    }
    var roots = nested.isEmpty() ? clients : clients.stream().filter(client -> !nested.contains(client)).toList();
    return roots.size() == 1 ? roots.get(0) : new CompositeDiscoveryClient(roots);
  }

  private static void collectDelegates(DiscoveryClient client, Set<DiscoveryClient> nested) {
    List<DiscoveryClient> delegates;
    if (client instanceof AggregatingDiscoveryClient aggregating) {
      delegates = aggregating.getDiscoveryClients();
    }
    else if (client instanceof CompositeDiscoveryClient composite) {
      delegates = composite.getDiscoveryClients();
    }
    else {
      return;
    }
    for (DiscoveryClient delegate : delegates) {
      if (nested.add(delegate)) {
        collectDelegates(delegate, nested);
      }
    }
  }

  @MissingBean
  public static SimpleDiscoveryClient simpleDiscoveryClient(SimpleDiscoveryProperties properties) {
    return new SimpleDiscoveryClient(properties);
  }

}
