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

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.TimeUnit;

import infra.beans.factory.annotation.Qualifier;
import infra.context.annotation.Bean;
import infra.context.annotation.Configuration;
import infra.service.core.DefaultServiceInstance;
import infra.service.core.ServiceInstance;
import infra.service.discovery.AggregatingDiscoveryClient;
import infra.service.discovery.CompositeDiscoveryClient;
import infra.service.discovery.DiscoveryClient;
import infra.service.discovery.simple.SimpleDiscoveryClient;
import infra.service.discovery.simple.SimpleDiscoveryProperties;
import infra.test.context.runner.ApplicationContextRunner;
import infra.test.context.runner.AutoConfigurations;
import infra.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
class AggregatingDiscoveryClientAutoConfigurationTests {

  private final DiscoveryClient east = mock(DiscoveryClient.class);

  private final DiscoveryClient west = mock(DiscoveryClient.class);

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(DiscoveryClientAutoConfiguration.class))
          .withBean("east", DiscoveryClient.class, () -> east)
          .withBean("west", DiscoveryClient.class, () -> west);

  @Test
  void anExplicitAggregateReplacesItsMembersAndKeepsStaticDiscoveryAsFallback() {
    when(east.getOrder()).thenReturn(-1);
    when(east.getInstances("orders")).thenReturn(List.of(new DefaultServiceInstance("a", "orders", "east", 80, false)));
    when(west.getInstances("orders")).thenReturn(List.of(new DefaultServiceInstance("b", "orders", "west", 80, false)));
    when(east.instances("orders")).thenReturn(Future.ok(List.of()));
    when(west.instances("orders")).thenReturn(Future.ok(List.of()));

    runner.withUserConfiguration(RegistryConfiguration.class)
            .withPropertyValues("infra.service.discovery.simple.instances.orders[0].host=static",
                    "infra.service.discovery.simple.instances.orders[0].port=8000")
            .run(context -> {
              assertThat(context).hasNotFailed();
              var primary = (CompositeDiscoveryClient) context.getBean(DiscoveryClient.class);
              var registries = context.getBean(AggregatingDiscoveryClient.class);
              assertThat(primary.getDiscoveryClients())
                      .containsExactly(registries, context.getBean(SimpleDiscoveryClient.class));
              assertThat(primary.getInstances("orders")).extracting(ServiceInstance::getHost)
                      .containsExactly("east", "west");
              assertThat(primary.instances("orders").get(5, TimeUnit.SECONDS))
                      .extracting(ServiceInstance::getHost).containsExactly("static");
              verify(east).instances("orders");
              verify(west).instances("orders");
            });
  }

  @Test
  void usesTheExplicitRootWhenOnlyItsDescendantsAreAlsoBeans() {
    var fallback = new SimpleDiscoveryClient(new SimpleDiscoveryProperties());
    var registries = new AggregatingDiscoveryClient(List.of(east, west));
    var root = new CompositeDiscoveryClient(List.of(registries, fallback));

    runner.withBean(SimpleDiscoveryClient.class, () -> fallback)
            .withBean(CompositeDiscoveryClient.class, () -> root)
            .run(context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(DiscoveryClient.class)).isSameAs(root);
            });
  }

  /**
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/28
   */
  @Configuration(proxyBeanMethods = false)
  static class RegistryConfiguration {

    @Bean
    AggregatingDiscoveryClient registries(@Qualifier("east") DiscoveryClient east,
            @Qualifier("west") DiscoveryClient west) {
      return new AggregatingDiscoveryClient(List.of(east, west));
    }

  }

}
