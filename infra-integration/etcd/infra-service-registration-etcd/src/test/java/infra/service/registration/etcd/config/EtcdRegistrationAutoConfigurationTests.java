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

package infra.service.registration.etcd.config;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import infra.service.api.ServiceMetadata;
import infra.service.discovery.etcd.EtcdDiscoveryClient;
import infra.service.discovery.etcd.EtcdDiscoveryProperties;
import infra.service.discovery.etcd.config.EtcdDiscoveryAutoConfiguration;
import infra.service.provider.ServiceProviderServer;
import infra.service.provider.config.ServiceProviderAutoConfiguration;
import infra.service.registration.config.AutoServiceRegistrationAutoConfiguration;
import infra.service.registration.etcd.EtcdAutoServiceRegistration;
import infra.service.registration.etcd.EtcdRegistrationFactory;
import infra.service.registration.etcd.EtcdRegistrationProperties;
import infra.service.registration.etcd.EtcdServiceRegistry;
import infra.test.context.runner.ApplicationContextRunner;
import infra.test.context.runner.AutoConfigurations;
import io.etcd.jetcd.Client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
class EtcdRegistrationAutoConfigurationTests {

  private final ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(
          AutoConfigurations.of(AutoServiceRegistrationAutoConfiguration.class,
                  EtcdRegistrationAutoConfiguration.class, EtcdDiscoveryAutoConfiguration.class));

  @Test
  void requiresOptInAndHonorsGlobalRegistrationSwitch() {
    runner.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(EtcdServiceRegistry.class)
            .doesNotHaveBean(Client.class));
    runner.withPropertyValues("infra.service.registration.enabled=false", "infra.service.registration.etcd.enabled=true")
            .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(EtcdServiceRegistry.class)
                    .doesNotHaveBean(Client.class));
    runner.withPropertyValues("infra.service.discovery.etcd.enabled=true")
            .run(context -> assertThat(context).hasSingleBean(EtcdDiscoveryClient.class)
                    .doesNotHaveBean(EtcdServiceRegistry.class));
  }

  @Test
  void disablingRegistrationLeavesEtcdDiscoveryEnabled() {
    runner.withPropertyValues("infra.service.registration.enabled=false",
            "infra.service.registration.etcd.enabled=true", "infra.service.discovery.etcd.enabled=true")
            .run(context -> assertThat(context).hasNotFailed().hasSingleBean(EtcdDiscoveryClient.class)
                    .doesNotHaveBean(EtcdServiceRegistry.class));
  }

  @Test
  void sharesOneClientAndBindsCommonDefaultsAndIndependentAdapterSettings() {
    runner.withPropertyValues("infra.service.registration.etcd.enabled=true", "infra.service.discovery.etcd.enabled=true",
            "infra.service.etcd.endpoints=https://etcd.local:2379", "infra.service.etcd.timeout=500ms",
            "infra.service.etcd.prefix=/test", "infra.service.registration.etcd.lease-ttl=20",
            "infra.service.discovery.etcd.order=5").run(context -> {
      assertThat(context).hasNotFailed().hasSingleBean(Client.class).hasSingleBean(EtcdServiceRegistry.class)
              .hasSingleBean(EtcdDiscoveryClient.class).doesNotHaveBean(EtcdAutoServiceRegistration.class);
      var registration = context.getBean(EtcdRegistrationProperties.class);
      var discovery = context.getBean(EtcdDiscoveryProperties.class);
      assertThat(registration.getEndpoints()).containsExactly(URI.create("https://etcd.local:2379"));
      assertThat(discovery.getEndpoints()).isEqualTo(registration.getEndpoints());
      assertThat(discovery.getTimeout()).isEqualTo(Duration.ofMillis(500));
      assertThat(registration.getLeaseTtl()).isEqualTo(Duration.ofSeconds(20));
      assertThat(registration.getPrefix()).isEqualTo("/test");
      assertThat(discovery.getOrder()).isEqualTo(5);
    });
  }

  @Test
  void rejectsAmbiguousConnectionSettingsAndInvalidTtl() {
    var enabled = runner.withPropertyValues("infra.service.registration.etcd.enabled=true");
    enabled.withPropertyValues("infra.service.discovery.etcd.enabled=true",
            "infra.service.discovery.etcd.endpoints=http://other:2379")
            .run(context -> assertThat(context).hasFailed().getFailure()
                    .hasRootCauseMessage("Configure shared etcd connection settings under infra.service.etcd"));
    enabled.withPropertyValues("infra.service.registration.etcd.lease-ttl=500ms")
            .run(context -> assertThat(context).hasFailed().getFailure()
                    .hasRootCauseMessage("Lease TTL must be positive whole seconds"));
  }

  @Test
  void bindsWithoutDiscoveryAndUsesAnExistingClient() {
    var client = mock(Client.class);
    runner.withConfiguration(AutoConfigurations.of(ServiceProviderAutoConfiguration.class))
            .withBean(Client.class, () -> client)
            .withPropertyValues("infra.service.registration.enabled=true", "infra.service.registration.etcd.enabled=true",
                    "infra.service.discovery.enabled=false",
                    "infra.service.server.bind-address=127.0.0.1", "infra.service.server.port=0",
                    "infra.service.registration.etcd.host=public.example.org", "infra.service.registration.etcd.port=9090",
                    "infra.service.registration.etcd.secure=true").run(context -> {
              assertThat(context).hasNotFailed().hasSingleBean(Client.class)
                      .hasSingleBean(EtcdAutoServiceRegistration.class);
              assertThat(context.getBean(Client.class)).isSameAs(client);
              assertThat(context.getBean(ServiceProviderServer.class).getBoundAddress().getPort()).isPositive();
              var registration = context.getBean(EtcdRegistrationFactory.class)
                      .createRegistration(new ServiceMetadata("test", null, List.of()));
              assertThat(registration.getInstanceId()).isEqualTo("public.example.org:9090:test");
              assertThat(registration.isSecure()).isTrue();
              verifyNoInteractions(client);
            });
  }

  @Test
  void disabledServerDoesNotPublishInstances() {
    runner.withConfiguration(AutoConfigurations.of(ServiceProviderAutoConfiguration.class))
            .withPropertyValues("infra.service.registration.etcd.enabled=true", "infra.service.server.enabled=false")
            .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ServiceProviderServer.class)
                    .doesNotHaveBean(EtcdAutoServiceRegistration.class));
  }

}
