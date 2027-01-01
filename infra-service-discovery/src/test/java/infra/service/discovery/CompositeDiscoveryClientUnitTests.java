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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import infra.service.core.DefaultServiceInstance;
import infra.service.core.ServiceException;
import infra.service.core.ServiceInstance;
import infra.util.concurrent.Future;

import static org.assertj.core.api.BDDAssertions.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Mockito tests for Composite Discovery Client
 *
 * @author Sean Ruffatti
 */
@ExtendWith(MockitoExtension.class)
class CompositeDiscoveryClientUnitTests {

  private CompositeDiscoveryClient underTest;

  @Mock
  private DiscoveryClient client1;

  @Mock
  private DiscoveryClient client2;

  @BeforeEach
  void setUp() {
    underTest = new CompositeDiscoveryClient(Arrays.asList(client1, client2));
  }

  @Test
  void shouldRetrieveInstancesByServiceId() {
    ServiceInstance serviceInstance1 = new DefaultServiceInstance("instance1", "serviceId", "https://s1", 8443,
            true);
    when(client1.getInstances("serviceId")).thenReturn(Collections.singletonList(serviceInstance1));

    List<ServiceInstance> serviceInstances = underTest.getInstances("serviceId");

    then(serviceInstances.get(0).getInstanceId()).isEqualTo("instance1");
    then(serviceInstances.get(0).getServiceId()).isEqualTo("serviceId");
    then(serviceInstances.get(0).getHost()).isEqualTo("https://s1");
    then(serviceInstances.get(0).getPort()).isEqualTo(8443);
  }

  @Test
  void instancesWaitsForAnEmptyResultBeforeQueryingTheNextClient() throws Exception {
    var first = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    ServiceInstance instance = new DefaultServiceInstance("node", "orders", "localhost", 8080, false);
    when(client1.instances("orders")).thenReturn(first);
    when(client2.instances("orders")).thenReturn(Future.ok(List.of(instance)));

    var result = underTest.instances("orders");
    then(result.isDone()).isFalse();
    verifyNoInteractions(client2);
    first.trySuccess(List.of());
    then(result.get(5, TimeUnit.SECONDS)).containsExactly(instance);
    verify(client1).instances("orders");
    verify(client2).instances("orders");
  }

  @Test
  void instancesStopsOnAMatchOrFailure() throws Exception {
    ServiceInstance instance = new DefaultServiceInstance("node", "orders", "localhost", 8080, false);
    var failure = new ServiceException("registry unavailable");
    when(client1.instances("orders")).thenReturn(Future.ok(List.of(instance))).thenReturn(Future.failed(failure));

    then(underTest.instances("orders").get(5, TimeUnit.SECONDS)).containsExactly(instance);
    var failed = underTest.instances("orders");
    then(failed.await(5, TimeUnit.SECONDS)).isTrue();
    then(failed.getCause()).isSameAs(failure);
    verifyNoInteractions(client2);
  }

  @Test
  void cancellingInstancesCancelsTheActiveLookup() throws Exception {
    var second = Future.<List<ServiceInstance>>forPromise(Runnable::run);
    when(client1.instances("orders")).thenReturn(Future.ok(List.of(), Runnable::run));
    when(client2.instances("orders")).thenReturn(second);

    var result = underTest.instances("orders");
    verify(client2).instances("orders");
    then(result.cancel()).isTrue();
    then(second.await(5, TimeUnit.SECONDS)).isTrue();
    then(second.isCancelled()).isTrue();
  }

  @Test
  void servicesPreservesClientOrderAndRemovesDuplicates() throws Exception {
    when(client1.services()).thenReturn(Future.ok(List.of("orders", "users")));
    when(client2.services()).thenReturn(Future.ok(List.of("users", "billing")));

    then(underTest.services().get(5, TimeUnit.SECONDS)).containsExactly("orders", "users", "billing");
  }

  @Test
  void shouldReturnServiceIds() {
    when(client1.getServices()).thenReturn(Collections.singletonList("serviceId1"));
    when(client2.getServices()).thenReturn(Collections.singletonList("serviceId2"));

    List<String> services = underTest.getServices();

    then(services.size()).isEqualTo(2);
    then(services).containsOnlyOnce("serviceId1", "serviceId2");
  }

  @Test
  void shouldReturnAllDiscoveryClients() {
    then(underTest.getDiscoveryClients()).containsOnlyOnce(client1, client2);
  }

  @Test
  void shouldCallProbeNowOnAllDiscoveryClients() {
    underTest.probeNow();

    verify(client1).probeNow();
    verify(client1, never()).getServices();
    verify(client2).probeNow();
    verify(client2, never()).getServices();
  }

  @Test
  void probeWaitsForAllClientsAndPropagatesFailure() throws Exception {
    var second = Future.<Void>forPromise(Runnable::run);
    when(client1.probe()).thenReturn(Future.ok());
    when(client2.probe()).thenReturn(second);

    var result = underTest.probe();
    then(result.isDone()).isFalse();
    var failure = new ServiceException("unavailable");
    second.tryFailure(failure);
    then(result.await(5, TimeUnit.SECONDS)).isTrue();
    then(result.getCause()).isSameAs(failure);
    verify(client1).probe();
    verify(client2).probe();
  }

}
