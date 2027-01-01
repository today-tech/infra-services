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

import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import infra.logging.Logger;
import infra.logging.LoggerFactory;
import infra.service.core.ServiceException;
import infra.service.etcd.EtcdServiceInstances;
import infra.service.registration.ServiceRegisterFailedException;
import infra.service.registration.ServiceRegistry;
import infra.util.Assert;
import infra.util.concurrent.CustomizableThreadFactory;
import io.etcd.jetcd.ByteSequence;
import io.etcd.jetcd.Client;
import io.etcd.jetcd.common.exception.ErrorCode;
import io.etcd.jetcd.common.exception.EtcdException;
import io.etcd.jetcd.lease.LeaseKeepAliveResponse;
import io.etcd.jetcd.op.Cmp;
import io.etcd.jetcd.op.CmpTarget;
import io.etcd.jetcd.op.Op;
import io.etcd.jetcd.options.PutOption;
import io.etcd.jetcd.support.CloseableClient;
import io.grpc.stub.StreamObserver;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Publishes each instance with a dedicated lease. Registration and withdrawal
 * wait for etcd on the calling thread. jetcd renews the leases; a separate
 * worker restores lost leases without blocking the transport callbacks.
 * <p>
 * Use the same registration object to change status or unregister. Closing
 * releases this registry's leases and recovery worker, leaving the supplied
 * client open. A subsequent lifecycle start can register fresh instances.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
public final class EtcdServiceRegistry implements ServiceRegistry<EtcdRegistration, EtcdServiceRegistry.Status> {

  private static final Logger log = LoggerFactory.getLogger(EtcdServiceRegistry.class);

  private final Client client;

  private final String prefix;

  private final long ttl;

  private final long timeoutMillis;

  private final Map<EtcdRegistration, Binding> bindings = new IdentityHashMap<>();

  private @Nullable ScheduledExecutorService recovery;

  public EtcdServiceRegistry(Client client, EtcdRegistrationProperties properties) {
    Assert.notNull(client, "Client is required");
    this.client = client;
    this.prefix = EtcdServiceInstances.prefix(properties.getPrefix());
    this.ttl = properties.getLeaseTtl().getSeconds();
    Assert.isTrue(ttl > 0 && properties.getLeaseTtl().getNano() == 0, "Lease TTL must be positive whole seconds");
    this.timeoutMillis = properties.getTimeout().toMillis();
    Assert.isTrue(timeoutMillis > 0, "etcd registration timeout must be at least 1ms");
  }

  @Override
  public synchronized void register(EtcdRegistration registration) {
    if (bindings.containsKey(registration)) {
      return;
    }
    try {
      String path = prefix + EtcdServiceInstances.segment(registration.getServiceId()) + "/"
              + EtcdServiceInstances.segment(registration.getInstanceId());
      ByteSequence key = ByteSequence.from(path, UTF_8);
      publish(registration, key, EtcdServiceInstances.encode(registration), 0);
    }
    catch (RuntimeException ex) {
      throw new ServiceRegisterFailedException(registration, ex);
    }
  }

  private void publish(EtcdRegistration registration, ByteSequence key, ByteSequence value, long revision) {
    var leases = client.getLeaseClient();
    long leaseId = await(leases.grant(ttl)).getID();
    try {
      var put = Op.put(key, value, PutOption.builder().withLeaseId(leaseId).build());
      var transaction = client.getKVClient().txn()
              .If(new Cmp(key, Cmp.Op.EQUAL, CmpTarget.modRevision(revision))).Then(put);
      if (!await(transaction.commit()).isSucceeded()) {
        throw new IllegalStateException("Instance key already owned or changed: " + key.toString(UTF_8));
      }
      if (recovery == null) {
        var threads = new CustomizableThreadFactory("etcd-registration-");
        threads.setDaemon(true);
        recovery = Executors.newSingleThreadScheduledExecutor(threads);
      }
      var binding = new Binding(registration, key, value, leaseId, recovery);
      binding.keepAlive = leases.keepAlive(leaseId, binding);
      bindings.put(registration, binding);
    }
    catch (RuntimeException | Error ex) {
      revoke(leaseId);
      throw ex;
    }
  }

  @Override
  public synchronized void unregister(EtcdRegistration registration) {
    Binding binding = bindings.remove(registration);
    if (binding != null) {
      binding.release();
    }
  }

  @Override
  public void setStatus(EtcdRegistration registration, Status status) {
    Assert.notNull(status, "Status is required");
    if (status == Status.UP) {
      register(registration);
    }
    else {
      unregister(registration);
    }
  }

  /**
   * Return the local publication state without a network round trip.
   */
  @Override
  public synchronized Status getStatus(EtcdRegistration registration) {
    Binding binding = bindings.get(registration);
    return binding != null && !binding.lost.get() ? Status.UP : Status.OUT_OF_SERVICE;
  }

  @Override
  public synchronized void close() {
    if (recovery != null) {
      recovery.shutdownNow();
      recovery = null;
    }
    bindings.values().forEach(Binding::release);
    bindings.clear();
  }

  private synchronized void recover(Binding previous) {
    if (bindings.get(previous.registration) != previous) {
      return;
    }
    try {
      // A failed stream can leave a live lease. Only replace our own revision
      // or create an absent key, never overwrite another process's registration.
      var entries = await(client.getKVClient().get(previous.key)).getKvs();
      long revision = 0;
      if (!entries.isEmpty()) {
        var entry = entries.get(0);
        if (entry.getLease() != previous.leaseId) {
          log.warn("Another process owns etcd key '{}'", previous.key.toString(UTF_8));
          unregister(previous.registration);
          return;
        }
        revision = entry.getModRevision();
      }
      publish(previous.registration, previous.key, previous.value, revision);
      previous.release();
    }
    catch (RuntimeException ex) {
      log.warn("Failed to restore etcd registration for " + previous.key.toString(UTF_8), ex);
      previous.scheduleRecovery();
    }
  }

  private void revoke(long leaseId) {
    try {
      await(client.getLeaseClient().revoke(leaseId));
    }
    catch (RuntimeException ex) {
      if (!(ex.getCause() instanceof EtcdException cause && cause.getErrorCode() == ErrorCode.NOT_FOUND)) {
        log.warn("Failed to revoke etcd lease " + leaseId + "; awaiting expiry", ex);
      }
    }
  }

  private <T> T await(CompletableFuture<T> operation) {
    try {
      return operation.get(timeoutMillis, TimeUnit.MILLISECONDS);
    }
    catch (InterruptedException ex) {
      operation.cancel(true);
      Thread.currentThread().interrupt();
      throw new ServiceException("Interrupted during etcd registration", ex);
    }
    catch (TimeoutException ex) {
      operation.cancel(true);
      throw new ServiceException("etcd registration timed out after " + timeoutMillis + "ms", ex);
    }
    catch (ExecutionException ex) {
      throw new ServiceException("etcd registration operation failed", ex.getCause());
    }
  }

  /**
   * Whether the instance should be visible to discovery clients.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/28
   */
  public enum Status {
    UP, OUT_OF_SERVICE
  }

  /**
   * One generation of a published registration. Callbacks never acquire the
   * registry monitor, which may be held while waiting for jetcd.
   *
   * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
   * @since 1.0 2026/12/28
   */
  private final class Binding implements StreamObserver<LeaseKeepAliveResponse> {

    final EtcdRegistration registration;

    final ByteSequence key;

    final ByteSequence value;

    final long leaseId;

    final ScheduledExecutorService worker;

    final AtomicBoolean lost = new AtomicBoolean();

    @Nullable CloseableClient keepAlive;

    Binding(EtcdRegistration registration, ByteSequence key, ByteSequence value, long leaseId,
            ScheduledExecutorService worker) {
      this.registration = registration;
      this.key = key;
      this.value = value;
      this.leaseId = leaseId;
      this.worker = worker;
    }

    @Override
    public void onNext(LeaseKeepAliveResponse response) {
      if (response.getTTL() <= 0) {
        onCompleted();
      }
    }

    @Override
    public void onError(Throwable error) {
      onCompleted();
    }

    @Override
    public void onCompleted() {
      if (lost.compareAndSet(false, true)) {
        scheduleRecovery();
      }
    }

    void scheduleRecovery() {
      try {
        worker.schedule(() -> recover(this), 1, TimeUnit.SECONDS);
      }
      catch (RejectedExecutionException ignored) {
        // The registry has already stopped.
      }
    }

    void release() {
      lost.set(true);
      if (keepAlive != null) {
        try {
          keepAlive.close();
        }
        catch (RuntimeException ex) {
          log.warn("Failed to stop keep-alive for etcd lease " + leaseId, ex);
        }
      }
      revoke(leaseId);
    }
  }

}
