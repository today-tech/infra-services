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

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import infra.service.core.DefaultServiceInstance;
import infra.service.core.ServiceException;
import infra.service.core.ServiceInstance;
import infra.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
class AggregatingDiscoveryClientTests {

  private final DiscoveryClient first = mock(DiscoveryClient.class);

  private final DiscoveryClient second = mock(DiscoveryClient.class);

  private final AggregatingDiscoveryClient client = new AggregatingDiscoveryClient(List.of(first, second));

  @Test
  void groupsKeepAnImmutableSnapshotOfTheSuppliedClients() {
    var clients = new ArrayList<>(List.of(first, second));
    var aggregate = new AggregatingDiscoveryClient(clients);
    var composite = new CompositeDiscoveryClient(clients);
    clients.clear();

    assertThat(aggregate.getDiscoveryClients()).containsExactly(first, second);
    assertThat(composite.getDiscoveryClients()).containsExactly(first, second);
    assertThatThrownBy(() -> aggregate.getDiscoveryClients().clear()).isInstanceOf(UnsupportedOperationException.class);
    assertThatIllegalArgumentException().isThrownBy(() -> new AggregatingDiscoveryClient(List.of()));
  }

  @Test
  void mergesByAddressAndKeepsTheFirstRecordInClientOrder() {
    var original = new DefaultServiceInstance("one", "orders", "node", 8080, true, Map.of("zone", "east"));
    var duplicate = new DefaultServiceInstance("other-id", "orders", "NODE", 8080, false, Map.of("zone", "west"));
    var anotherPort = new DefaultServiceInstance("two", "orders", "node", 8081, false);
    var anotherHost = new DefaultServiceInstance("one", "orders", "other", 8080, false);
    when(first.getInstances("orders")).thenReturn(List.of(original, anotherPort, original));
    when(second.getInstances("orders")).thenReturn(List.of(duplicate, anotherHost));

    var result = client.getInstances("orders");
    assertThat(result).containsExactly(original, anotherPort, anotherHost);
    assertThat(result.get(0)).isSameAs(original);
    assertThat(original.getMetadata()).containsOnlyKeys("zone").containsEntry("zone", "east");
  }

  @Test
  void startsAllLookupsAndMergesInClientOrderEvenWhenTheLastClientFinishesFirst() throws Exception {
    var left = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    var right = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    when(first.instances("orders")).thenReturn(left);
    when(second.instances("orders")).thenReturn(right);

    var result = client.instances("orders");
    verify(first).instances("orders");
    verify(second).instances("orders");
    var a = new DefaultServiceInstance("a", "orders", "one", 8080, false);
    var b = new DefaultServiceInstance("b", "orders", "two", 8080, false);
    var duplicate = new DefaultServiceInstance("c", "orders", "one", 8080, false);
    right.trySuccess(List.of(b, duplicate));
    assertThat(result.isDone()).isFalse();
    left.trySuccess(List.of(a));

    assertThat(result.get(5, TimeUnit.SECONDS)).containsExactly(a, b);
    assertThat(result.getNow()).containsExactly(a, b);
    verify(first).instances("orders");
    verify(second).instances("orders");
  }

  @Test
  void onlyAnEmptyAggregateFallsBackToTheNextClient() throws Exception {
    var fallback = mock(DiscoveryClient.class);
    var composite = new CompositeDiscoveryClient(List.of(client, fallback));
    var instance = new DefaultServiceInstance("node", "orders", "host", 8080, false);
    when(first.getInstances("orders")).thenReturn(List.of());
    when(second.getInstances("orders")).thenReturn(List.of(instance));
    assertThat(composite.getInstances("orders")).containsExactly(instance);
    verifyNoInteractions(fallback);

    when(first.instances("orders")).thenReturn(Future.ok(List.of()));
    when(second.instances("orders")).thenReturn(Future.ok(List.of()));
    when(fallback.instances("orders")).thenReturn(Future.ok(List.of(instance)));
    assertThat(composite.instances("orders").get(5, TimeUnit.SECONDS)).containsExactly(instance);
    verify(fallback).instances("orders");
  }

  @Test
  void failureDiscardsPartialResultsAndDoesNotTriggerFallback() throws Exception {
    var fallback = mock(DiscoveryClient.class);
    var composite = new CompositeDiscoveryClient(List.of(client, fallback));
    var failure = new ServiceException("unavailable");
    var instance = new DefaultServiceInstance("node", "orders", "host", 8080, false);
    when(first.getInstances("orders")).thenReturn(List.of(instance));
    when(second.getInstances("orders")).thenThrow(failure);
    assertThatThrownBy(() -> composite.getInstances("orders")).isSameAs(failure);

    var pending = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    when(first.instances("orders")).thenReturn(pending);
    when(second.instances("orders")).thenReturn(Future.failed(failure));
    var result = composite.instances("orders");
    assertThat(result.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(result.getCause()).isSameAs(failure);
    assertThat(pending.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(pending.isCancelled()).isTrue();
    verifyNoInteractions(fallback);
  }

  @Test
  void aSynchronousExceptionDuringStartupCancelsPreviousLookups() {
    var pending = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    var failure = new ServiceException("cannot start lookup");
    when(first.instances("orders")).thenReturn(pending);
    when(second.instances("orders")).thenThrow(failure);

    var result = client.instances("orders");
    assertThat(result.getCause()).isSameAs(failure);
    assertThat(pending.isCancelled()).isTrue();
  }

  @Test
  void cancellingTheAggregateCancelsEveryPendingLookup() throws Exception {
    var left = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    var right = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    when(first.instances("orders")).thenReturn(left);
    when(second.instances("orders")).thenReturn(right);

    assertThat(client.instances("orders").cancel()).isTrue();
    assertThat(left.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(right.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(left.isCancelled()).isTrue();
    assertThat(right.isCancelled()).isTrue();
  }

  @Test
  void cancellingOneLookupCancelsTheAggregateAndItsOtherLookups() throws Exception {
    var left = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    var right = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    when(first.instances("orders")).thenReturn(left);
    when(second.instances("orders")).thenReturn(right);

    var result = client.instances("orders");
    right.cancel();
    assertThat(result.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(result.isCancelled()).isTrue();
    assertThat(left.isCancelled()).isTrue();
  }

  @Test
  void listsDistinctServiceIdsAndProbesBothClients() throws Exception {
    when(first.getServices()).thenReturn(List.of("orders", "users"));
    when(second.getServices()).thenReturn(List.of("users", "billing"));
    when(first.services()).thenReturn(Future.ok(List.of("orders", "users")));
    when(second.services()).thenReturn(Future.ok(List.of("users", "billing")));
    when(first.probe()).thenReturn(Future.ok());
    when(second.probe()).thenReturn(Future.ok());

    assertThat(client.getServices()).containsExactly("orders", "users", "billing");
    assertThat(client.services().get(5, TimeUnit.SECONDS)).containsExactly("orders", "users", "billing");
    client.probeNow();
    verify(first).probeNow();
    verify(second).probeNow();
    assertThat(client.probe().get(5, TimeUnit.SECONDS)).isNull();
    verify(first).probe();
    verify(second).probe();
  }

}
