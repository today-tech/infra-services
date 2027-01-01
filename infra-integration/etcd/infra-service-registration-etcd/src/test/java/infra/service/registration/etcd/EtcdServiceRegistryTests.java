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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import infra.service.registration.ServiceRegisterFailedException;
import io.etcd.jetcd.Client;
import io.etcd.jetcd.KV;
import io.etcd.jetcd.Lease;
import io.etcd.jetcd.Txn;
import io.etcd.jetcd.kv.TxnResponse;
import io.etcd.jetcd.lease.LeaseGrantResponse;
import io.etcd.jetcd.lease.LeaseKeepAliveResponse;
import io.etcd.jetcd.op.Cmp;
import io.etcd.jetcd.op.Op;
import io.etcd.jetcd.support.CloseableClient;
import io.grpc.stub.StreamObserver;

import static infra.service.registration.etcd.EtcdServiceRegistry.Status.OUT_OF_SERVICE;
import static infra.service.registration.etcd.EtcdServiceRegistry.Status.UP;
import static java.util.concurrent.CompletableFuture.completedFuture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
class EtcdServiceRegistryTests {

  private final Client client = mock(Client.class);

  private final Lease leases = mock(Lease.class);

  private final KV kv = mock(KV.class);

  private final Txn txn = mock(Txn.class);

  private final CloseableClient stream = mock(CloseableClient.class);

  private final EtcdRegistration registration = new EtcdRegistration("one", "users", "localhost", 9000, false);

  private final EtcdRegistrationProperties properties = new EtcdRegistrationProperties();

  private final EtcdServiceRegistry registry = new EtcdServiceRegistry(client, properties);

  @BeforeEach
  void prepare() {
    when(client.getLeaseClient()).thenReturn(leases);
    when(client.getKVClient()).thenReturn(kv);
    var grant = mock(LeaseGrantResponse.class);
    when(grant.getID()).thenReturn(42L);
    when(leases.grant(15)).thenReturn(completedFuture(grant));
    when(leases.revoke(anyLong())).thenReturn(completedFuture(null));
    when(leases.keepAlive(eq(42L), any())).thenReturn(stream);
    when(kv.txn()).thenReturn(txn);
    when(txn.If(any(Cmp.class))).thenReturn(txn);
    when(txn.Then(any(Op.class))).thenReturn(txn);
    var success = mock(TxnResponse.class);
    when(success.isSucceeded()).thenReturn(true);
    when(txn.commit()).thenReturn(completedFuture(success));
  }

  @AfterEach
  void close() {
    registry.close();
    verify(client, never()).close();
  }

  @Test
  void registersOnceAndClosesOnlyItsOwnLease() {
    assertThat(registry.getStatus(registration)).isEqualTo(OUT_OF_SERVICE);
    registry.register(registration);
    registry.register(registration);
    assertThat(registry.getStatus(registration)).isEqualTo(UP);
    verify(leases).grant(15);
    verify(txn).commit();
    registry.setStatus(registration, OUT_OF_SERVICE);
    registry.unregister(registration);
    registry.close();
    assertThat(registry.getStatus(registration)).isEqualTo(OUT_OF_SERVICE);
    verify(stream).close();
    verify(leases).revoke(42);
    verify(kv, never()).delete(any());
  }

  @Test
  void validatesKeySegmentsAndAddressBeforeGrantingLeases() {
    registration.setServiceId("users/other");
    assertThatExceptionOfType(ServiceRegisterFailedException.class).isThrownBy(() -> registry.register(registration));
    registration.setServiceId("users");
    registration.setInstanceId(" ");
    assertThatExceptionOfType(ServiceRegisterFailedException.class).isThrownBy(() -> registry.register(registration));
    registration.setInstanceId("one");
    registration.setPort(0);
    assertThatExceptionOfType(ServiceRegisterFailedException.class).isThrownBy(() -> registry.register(registration));
    verifyNoInteractions(leases, kv);
  }

  @Test
  void revokesTheLeaseIfStartingKeepAliveFails() {
    var failure = new IllegalStateException("closed");
    when(leases.keepAlive(eq(42L), any())).thenThrow(failure);
    assertThatExceptionOfType(ServiceRegisterFailedException.class).isThrownBy(() -> registry.register(registration))
            .withCause(failure);
    verify(leases).revoke(42);
    assertThat(registry.getStatus(registration)).isEqualTo(OUT_OF_SERVICE);
  }

  @Test
  void cancelsTimedOutTransactionAndReleasesTheLease() {
    properties.setTimeout(Duration.ofMillis(10));
    var pending = new CompletableFuture<TxnResponse>();
    when(txn.commit()).thenReturn(pending);
    var timed = new EtcdServiceRegistry(client, properties);
    assertThatExceptionOfType(ServiceRegisterFailedException.class).isThrownBy(() -> timed.register(registration));
    assertThat(pending).isCancelled();
    verify(leases).revoke(42);
    verify(leases, never()).keepAlive(anyLong(), any());
  }

  @Test
  void revokesTheLeaseEvenWhenTheStreamFailsToClose() {
    registry.register(registration);
    doThrow(new IllegalStateException("closed")).when(stream).close();
    registry.close();
    verify(leases).revoke(42);
    assertThat(registry.getStatus(registration)).isEqualTo(OUT_OF_SERVICE);
  }

  @Test
  void lateStreamCallbacksCannotReviveAClosedRegistration() {
    registry.setStatus(registration, UP);
    ArgumentCaptor<StreamObserver<LeaseKeepAliveResponse>> observer = ArgumentCaptor.captor();
    verify(leases).keepAlive(eq(42L), observer.capture());
    registry.close();
    observer.getValue().onCompleted();
    observer.getValue().onError(new IllegalStateException("stale"));
    assertThat(registry.getStatus(registration)).isEqualTo(OUT_OF_SERVICE);
    verify(leases).grant(15);
    verify(leases).revoke(42);
  }

}
