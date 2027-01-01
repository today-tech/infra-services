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

package infra.service.discovery.etcd.config;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import infra.service.discovery.CompositeDiscoveryClient;
import infra.service.discovery.DiscoveryClient;
import infra.service.discovery.config.DiscoveryClientAutoConfiguration;
import infra.service.discovery.etcd.EtcdDiscoveryClient;
import infra.service.discovery.etcd.EtcdDiscoveryProperties;
import infra.service.discovery.simple.SimpleDiscoveryClient;
import infra.test.context.runner.ApplicationContextRunner;
import infra.test.context.runner.AutoConfigurations;
import io.etcd.jetcd.Client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/27
 */
class EtcdDiscoveryAutoConfigurationTests {

  private final ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(
          AutoConfigurations.of(DiscoveryClientAutoConfiguration.class, EtcdDiscoveryAutoConfiguration.class));

  @Test
  void requiresOptInAndHonorsTheGlobalSwitch() {
    runner.run(context -> {
      assertThat(context).hasNotFailed().doesNotHaveBean(Client.class).doesNotHaveBean(EtcdDiscoveryClient.class);
      assertThat(context.getBean(DiscoveryClient.class)).isInstanceOf(SimpleDiscoveryClient.class);
    });
    runner.withPropertyValues("infra.service.discovery.etcd.enabled=true", "infra.service.discovery.enabled=false")
            .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Client.class)
                    .doesNotHaveBean(DiscoveryClient.class));
  }

  @Test
  void bindsClusterSettingsAndContributesAnOrderedClient() {
    runner.withPropertyValues("infra.service.discovery.etcd.enabled=true",
            "infra.service.discovery.etcd.endpoints=http://node1:2379,http://node2:2379",
            "infra.service.discovery.etcd.prefix=/test/", "infra.service.discovery.etcd.timeout=750ms",
            "infra.service.discovery.etcd.order=-5").run(context -> {
      assertThat(context).hasNotFailed().hasSingleBean(Client.class).hasSingleBean(EtcdDiscoveryClient.class);
      var properties = context.getBean(EtcdDiscoveryProperties.class);
      assertThat(properties.isEnabled()).isTrue();
      assertThat(properties.getEndpoints())
              .containsExactly(URI.create("http://node1:2379"), URI.create("http://node2:2379"));
      assertThat(properties.getPrefix()).isEqualTo("/test/");
      assertThat(properties.getTimeout()).isEqualTo(Duration.ofMillis(750));
      var client = context.getBean(EtcdDiscoveryClient.class);
      assertThat(client.getOrder()).isEqualTo(-5);
      var composite = (CompositeDiscoveryClient) context.getBean(DiscoveryClient.class);
      assertThat(composite.getDiscoveryClients()).containsExactly(client, context.getBean(SimpleDiscoveryClient.class));
    });
  }

  @Test
  void usesTheApplicationClientWithoutCreatingAnotherConnection() {
    var client = mock(Client.class);
    runner.withBean(Client.class, () -> client).withPropertyValues("infra.service.discovery.etcd.enabled=true",
            "infra.service.discovery.etcd.endpoints=ignored").run(context -> {
      assertThat(context).hasNotFailed().hasSingleBean(Client.class).hasSingleBean(EtcdDiscoveryClient.class);
      assertThat(context.getBean(Client.class)).isSameAs(client);
      verifyNoInteractions(client);
    });
  }

  @Test
  void backsOffWhenTheApplicationProvidesEtcdDiscovery() {
    var custom = new EtcdDiscoveryClient(mock(Client.class), new EtcdDiscoveryProperties());
    runner.withBean(EtcdDiscoveryClient.class, () -> custom).withPropertyValues("infra.service.discovery.etcd.enabled=true")
            .run(context -> {
              assertThat(context).hasNotFailed().doesNotHaveBean(Client.class).hasSingleBean(EtcdDiscoveryClient.class);
              assertThat(context.getBean(EtcdDiscoveryClient.class)).isSameAs(custom);
            });
  }

  @Test
  void rejectsMixedTransportSecurityAndPartialCredentials() {
    var enabled = runner.withPropertyValues("infra.service.discovery.etcd.enabled=true");
    enabled.withPropertyValues("infra.service.discovery.etcd.endpoints=https://node1:2379,http://node2:2379")
            .run(context -> assertThat(context).hasFailed().getFailure()
                    .hasRootCauseInstanceOf(IllegalArgumentException.class));
    enabled.withPropertyValues("infra.service.discovery.etcd.username=reader")
            .run(context -> assertThat(context).hasFailed().getFailure()
                    .hasRootCauseInstanceOf(IllegalArgumentException.class));
  }

}
