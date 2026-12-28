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

package infra.service.discovery.etcd;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import infra.context.annotation.Configuration;
import infra.context.annotation.config.EnableAutoConfiguration;
import infra.service.client.DefaultRemotingOperationsProvider;
import infra.service.client.RemotingOperationsProvider;
import infra.service.core.ServiceInstance;
import infra.service.discovery.AggregatingDiscoveryClient;
import infra.service.discovery.DiscoveryClient;
import infra.service.remoting.ChannelAcceptor;
import infra.service.remoting.core.RemotingClient;
import infra.service.remoting.core.RemotingServer;
import infra.service.remoting.transport.netty.server.TcpServerTransport;
import infra.service.remoting.util.DefaultPayload;
import infra.test.context.runner.ApplicationContextRunner;
import io.etcd.jetcd.ByteSequence;
import io.etcd.jetcd.Client;
import reactor.core.publisher.Mono;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises auto-configuration and live reads within a unique test prefix.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/27
 */
@EnabledIfEnvironmentVariable(named = "INFRA_TEST_ETCD_ENDPOINT", matches = ".+")
class EtcdDiscoveryIntegrationTests {

  @Test
  void aggregatesTwoRegistryPrefixesAndReplacesAWithdrawnDuplicate() throws Exception {
    String prefix = "/infra/test/" + UUID.randomUUID() + "/";
    var east = new EtcdDiscoveryProperties();
    east.setPrefix(prefix + "east/");
    var west = new EtcdDiscoveryProperties();
    west.setPrefix(prefix + "west/");
    try (var client = Client.builder().endpoints(System.getenv("INFRA_TEST_ETCD_ENDPOINT")).build()) {
      var discovery = new AggregatingDiscoveryClient(List.of(
              new EtcdDiscoveryClient(client, east), new EtcdDiscoveryClient(client, west)));
      var primary = ByteSequence.from(east.getPrefix() + "orders/a", UTF_8);
      var duplicate = ByteSequence.from(west.getPrefix() + "orders/b", UTF_8);
      var other = ByteSequence.from(west.getPrefix() + "orders/c", UTF_8);
      var address = ByteSequence.from("{\"host\":\"127.0.0.1\",\"port\":8000}", UTF_8);
      var kv = client.getKVClient();
      try {
        kv.put(primary, address).get(5, TimeUnit.SECONDS);
        kv.put(duplicate, address).get(5, TimeUnit.SECONDS);
        kv.put(other, ByteSequence.from("{\"host\":\"127.0.0.1\",\"port\":8001}", UTF_8)).get(5, TimeUnit.SECONDS);
        assertThat(discovery.instances("orders").get(5, TimeUnit.SECONDS))
                .extracting(ServiceInstance::getInstanceId).containsExactly("a", "c");
        kv.delete(primary).get(5, TimeUnit.SECONDS);
        assertThat(discovery.getInstances("orders")).extracting(ServiceInstance::getInstanceId).containsExactly("b", "c");
      }
      finally {
        kv.delete(primary).get(5, TimeUnit.SECONDS);
        kv.delete(duplicate).get(5, TimeUnit.SECONDS);
        kv.delete(other).get(5, TimeUnit.SECONDS);
      }
    }
  }

  @Test
  void discoversLiveInstancesAndFallsBackToStaticAddressesAfterRemoval() {
    String prefix = "/infra/test/" + UUID.randomUUID() + "/";
    var connection = new AtomicReference<RemotingClient>();
    new ApplicationContextRunner().withUserConfiguration(Config.class)
            .withPropertyValues("infra.service.discovery.etcd.enabled=true",
                    "infra.service.discovery.etcd.endpoints=" + System.getenv("INFRA_TEST_ETCD_ENDPOINT"),
                    "infra.service.discovery.etcd.prefix=" + prefix,
                    "infra.service.discovery.simple.instances.user[0].host=static",
                    "infra.service.discovery.simple.instances.user[0].port=8000")
            .run(context -> {
              assertThat(context).hasNotFailed();
              var discovery = context.getBean(DiscoveryClient.class);
              var kv = context.getBean(Client.class).getKVClient();
              var user = ByteSequence.from(prefix + "user/node-1", UTF_8);
              var users = ByteSequence.from(prefix + "users/node-2", UTF_8);
              var server = RemotingServer.create(ChannelAcceptor.forRequestResponse(request -> {
                request.release();
                return Mono.just(DefaultPayload.create("found"));
              })).bindNow(TcpServerTransport.create("127.0.0.1", 0));
              try {
                var value = ByteSequence.from("{\"host\":\"127.0.0.1\",\"port\":" + server.address().getPort() + "}", UTF_8);
                discovery.probe().get(5, TimeUnit.SECONDS);
                kv.put(users, value).get(5, TimeUnit.SECONDS);
                assertThat(discovery.getInstances("user")).extracting(ServiceInstance::getHost).containsExactly("static");
                kv.put(user, value).get(5, TimeUnit.SECONDS);
                assertThat(discovery.services().get(5, TimeUnit.SECONDS)).containsExactlyInAnyOrder("user", "users");
                assertThat(discovery.getInstances("user")).extracting(ServiceInstance::getInstanceId)
                        .containsExactly("node-1");
                var provider = (DefaultRemotingOperationsProvider) context.getBean(RemotingOperationsProvider.class);
                connection.set((RemotingClient) provider.getRemotingOperations("user"));
                verifyRequest(connection.get());
                kv.delete(user).get(5, TimeUnit.SECONDS);
                assertThat(discovery.instances("user").get(5, TimeUnit.SECONDS))
                        .extracting(ServiceInstance::getHost).containsExactly("static");
              }
              finally {
                server.dispose();
                kv.delete(user).get(5, TimeUnit.SECONDS);
                kv.delete(users).get(5, TimeUnit.SECONDS);
              }
            });
    connection.get().onClose().block(Duration.ofSeconds(5));
  }

  private static void verifyRequest(RemotingClient client) {
    var response = client.requestResponse(Mono.just(DefaultPayload.create("locate"))).block(Duration.ofSeconds(5));
    assertThat(response).isNotNull();
    try {
      assertThat(response.getDataUtf8()).isEqualTo("found");
    }
    finally {
      response.release();
    }
  }

  @Configuration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  static class Config {

  }

}
