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

package infra.service.registration.etcd;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import infra.context.annotation.Configuration;
import infra.context.annotation.config.EnableAutoConfiguration;
import infra.service.api.ServiceMetadata;
import infra.service.api.ServiceMetadataProvider;
import infra.service.discovery.DiscoveryClient;
import infra.service.discovery.etcd.EtcdDiscoveryClient;
import infra.service.provider.ServiceProviderServer;
import infra.service.registration.ServiceRegisterFailedException;
import infra.stereotype.Service;
import infra.test.context.runner.ApplicationContextRunner;
import io.etcd.jetcd.ByteSequence;
import io.etcd.jetcd.Client;
import io.etcd.jetcd.KV;
import io.etcd.jetcd.options.LeaseOption;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.awaitility.Awaitility.await;

/**
 * Exercises a real provider, jetcd lease renewal, discovery and withdrawal.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
@EnabledIfEnvironmentVariable(named = "INFRA_TEST_ETCD_ENDPOINT", matches = ".+")
class EtcdRegistrationIntegrationTests {

  private final String prefix = "/infra/test/" + UUID.randomUUID() + "/";

  private final ByteSequence key = ByteSequence.from(prefix + "orders/node-1", UTF_8);

  private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class)
          .withPropertyValues("infra.service.etcd.endpoints=" + System.getenv("INFRA_TEST_ETCD_ENDPOINT"),
                  "infra.service.etcd.prefix=" + prefix, "infra.service.registration.etcd.enabled=true",
                  "infra.service.registration.etcd.instance-id=node-1", "infra.service.registration.etcd.lease-ttl=3s",
                  "infra.service.registration.etcd.metadata.zone=east", "infra.service.server.port=0",
                  "infra.service.server.bind-address=127.0.0.1");

  @Test
  void advertisesTheBoundPortKeepsTheLeaseAliveAndRecoversAfterRevocation() {
    runner.withBean(OrdersImpl.class).withBean(ServiceMetadataProvider.class,
            () -> type -> new ServiceMetadata("orders", "v1", List.of(type.getName()), Map.of("group", "test")))
            .withPropertyValues("infra.service.discovery.etcd.enabled=true", "infra.service.registration.fail-fast=true")
            .run(context -> {
              assertThat(context).hasNotFailed().hasSingleBean(Client.class).hasSingleBean(EtcdDiscoveryClient.class);
              var client = context.getBean(Client.class);
              var discovery = context.getBean(DiscoveryClient.class);
              var lifecycle = context.getBean(EtcdAutoServiceRegistration.class);
              var server = context.getBean(ServiceProviderServer.class);
              assertThat(lifecycle.isRunning()).isTrue();
              assertThat(lifecycle.getPhase()).isGreaterThan(server.getPhase());
              var instances = discovery.getInstances("orders");
              assertThat(instances).hasSize(1);
              var instance = instances.get(0);
              assertThat(instance.getInstanceId()).isEqualTo("node-1");
              assertThat(instance.getHost()).isEqualTo("127.0.0.1");
              assertThat(instance.getPort()).isPositive().isEqualTo(server.getBoundAddress().getPort());
              assertThat(instance.getMetadata()).containsEntry("group", "test").containsEntry("version", "v1")
                      .containsEntry("zone", "east");
              try (var socket = new Socket()) {
                socket.connect(new InetSocketAddress(instance.getHost(), instance.getPort()), 2000);
              }
              KV kv = client.getKVClient();
              long original = leaseId(kv);
              assertThat(original).isNotZero();
              long ttl = client.getLeaseClient().timeToLive(original, LeaseOption.DEFAULT).get(5, SECONDS).getGrantedTTL();
              await().during(Duration.ofSeconds(ttl + 1)).atMost(Duration.ofSeconds(ttl + 5))
                      .until(() -> leaseId(kv) == original);
              client.getLeaseClient().revoke(original).get(5, SECONDS);
              await().atMost(Duration.ofSeconds(12)).until(() -> {
                long current = leaseId(kv);
                return current != 0 && current != original;
              });
              assertThat(discovery.getInstances("orders")).containsExactly(instance);
              lifecycle.stop();
              assertThat(discovery.getInstances("orders")).isEmpty();
              lifecycle.start();
              assertThat(discovery.getInstances("orders")).containsExactly(instance);
              context.stop();
              assertThat(leaseId(kv)).isZero();
              assertThat(server.isRunning()).isFalse();
            });
  }

  @Test
  void refusesDuplicateOwnershipAndDoesNotDeleteAReplacementOnShutdown() {
    runner.withPropertyValues("infra.service.discovery.enabled=false").run(context -> {
      assertThat(context).hasNotFailed().hasSingleBean(EtcdAutoServiceRegistration.class)
              .doesNotHaveBean(DiscoveryClient.class);
      var registry = context.getBean(EtcdServiceRegistry.class);
      var kv = context.getBean(Client.class).getKVClient();
      var registration = new EtcdRegistration("node-1", "orders", "127.0.0.1", 9000, false);
      registry.register(registration);
      long initial = leaseId(kv);
      registry.register(registration);
      assertThat(leaseId(kv)).isEqualTo(initial);
      var duplicate = new EtcdRegistration("node-1", "orders", "127.0.0.1", 9001, false);
      assertThatExceptionOfType(ServiceRegisterFailedException.class).isThrownBy(() -> registry.register(duplicate));
      assertThat(leaseId(kv)).isEqualTo(initial);
      registry.setStatus(registration, EtcdServiceRegistry.Status.OUT_OF_SERVICE);
      assertThat(kv.get(key).get(5, SECONDS).getKvs()).isEmpty();
      registry.setStatus(registration, EtcdServiceRegistry.Status.UP);
      assertThat(leaseId(kv)).isNotZero().isNotEqualTo(initial);
      var replacement = ByteSequence.from("replacement", UTF_8);
      try {
        kv.put(key, replacement).get(5, SECONDS);
        registry.unregister(registration);
        assertThat(kv.get(key).get(5, SECONDS).getKvs().get(0).getValue()).isEqualTo(replacement);
      }
      finally {
        kv.delete(key).get(5, SECONDS);
      }
    });
  }

  private long leaseId(KV kv) throws Exception {
    var entries = kv.get(key).get(5, SECONDS).getKvs();
    return entries.isEmpty() ? 0 : entries.get(0).getLease();
  }

  @Configuration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  static class Config {

  }

  @Service
  interface Orders {

    String lookup();
  }

  @Service
  static class OrdersImpl implements Orders {

    @Override
    public String lookup() {
      return "ok";
    }
  }

}
