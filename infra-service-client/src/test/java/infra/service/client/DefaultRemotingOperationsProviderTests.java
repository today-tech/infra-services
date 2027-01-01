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

package infra.service.client;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import infra.service.core.DefaultServiceInstance;
import infra.service.core.ServiceException;
import infra.service.core.ServiceInstance;
import infra.service.discovery.DiscoveryClient;
import infra.service.remoting.ChannelAcceptor;
import infra.service.remoting.core.RemotingClient;
import infra.service.remoting.core.RemotingServer;
import infra.service.remoting.transport.netty.server.CloseableChannel;
import infra.service.remoting.transport.netty.server.TcpServerTransport;
import infra.service.remoting.util.DefaultPayload;
import infra.util.concurrent.Future;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/27
 */
class DefaultRemotingOperationsProviderTests {

  @Test
  void retriesDiscoveryOffTheTimerThreadAndStopsOnClose() throws Exception {
    var discovery = mock(DiscoveryClient.class, CALLS_REAL_METHODS);
    var refreshed = new CompletableFuture<Boolean>();
    doThrow(new ServiceException("etcd unavailable")).doAnswer(call -> {
      refreshed.complete(Schedulers.isInNonBlockingThread());
      return List.of();
    }).when(discovery).getInstances("orders");
    var provider = new DefaultRemotingOperationsProvider(discovery);
    RemotingClient client;
    try (provider) {
      provider.setDiscoveryPeriod(Duration.ofMillis(20));
      client = (RemotingClient) provider.getRemotingOperations("orders");
      assertThat(refreshed.get(5, TimeUnit.SECONDS)).isFalse();
      assertThat(provider.getRemotingOperations("orders")).isSameAs(client);
    }
    client.onClose().block(Duration.ofSeconds(5));
    assertThatIllegalStateException().isThrownBy(() -> provider.getRemotingOperations("orders"));
  }

  @Test
  void retriesACancelledLookupAndCancelsTheOutstandingLookupOnClose() throws Exception {
    var discovery = mock(DiscoveryClient.class);
    var first = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    var pending = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    var started = new CountDownLatch(1);
    var retried = new CountDownLatch(1);
    when(discovery.instances("orders")).thenAnswer(call -> {
      started.countDown();
      return first;
    }).thenAnswer(call -> {
      retried.countDown();
      return pending;
    });

    try (var provider = new DefaultRemotingOperationsProvider(discovery)) {
      provider.setDiscoveryPeriod(Duration.ofMillis(20));
      provider.getRemotingOperations("orders");
      assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
      first.cancel();
      assertThat(retried.await(5, TimeUnit.SECONDS)).isTrue();
    }
    assertThat(pending.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(pending.isCancelled()).isTrue();
    verify(discovery, times(2)).instances("orders");
  }

  @Test
  void retainsLastTargetsOnFailureAndReplacesAMovedInstance() throws Exception {
    var discovery = mock(DiscoveryClient.class);
    var first = server("first");
    var second = server("second");
    var failed = new CountDownLatch(1);
    var move = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    var updated = new CountDownLatch(1);
    when(discovery.instances("orders")).thenReturn(Future.ok(List.of(instance(first))))
            .thenReturn(Future.failed(new ServiceException("registry unavailable")))
            .thenAnswer(call -> {
              failed.countDown();
              return move;
            })
            .thenAnswer(call -> {
              updated.countDown();
              return Future.ok(List.of(instance(second)));
            });
    try (var provider = new DefaultRemotingOperationsProvider(discovery)) {
      provider.setDiscoveryPeriod(Duration.ofMillis(20));
      var client = (RemotingClient) provider.getRemotingOperations("orders");
      assertThat(failed.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(request(client)).isEqualTo("first");
      move.trySuccess(List.of(instance(second)));
      assertThat(updated.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(request(client)).isEqualTo("second");
    }
    finally {
      first.dispose();
      second.dispose();
    }
  }

  private static CloseableChannel server(String name) {
    return RemotingServer.create(ChannelAcceptor.forRequestResponse(request -> {
      request.release();
      return Mono.just(DefaultPayload.create(name));
    })).bindNow(TcpServerTransport.create("127.0.0.1", 0));
  }

  private static DefaultServiceInstance instance(CloseableChannel server) {
    return new DefaultServiceInstance("node-1", "orders", "127.0.0.1", server.address().getPort(), false);
  }

  private static String request(RemotingClient client) {
    var response = client.requestResponse(Mono.just(DefaultPayload.create("locate"))).block(Duration.ofSeconds(5));
    assertThat(response).isNotNull();
    try {
      return response.getDataUtf8();
    }
    finally {
      response.release();
    }
  }

}
