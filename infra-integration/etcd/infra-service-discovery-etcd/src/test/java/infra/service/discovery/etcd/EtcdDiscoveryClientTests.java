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

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.google.protobuf.ByteString;

import infra.service.core.ServiceException;
import io.etcd.jetcd.ByteSequence;
import io.etcd.jetcd.Client;
import io.etcd.jetcd.KV;
import io.etcd.jetcd.api.RangeResponse;
import io.etcd.jetcd.kv.GetResponse;
import io.etcd.jetcd.options.GetOption;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/27
 */
class EtcdDiscoveryClientTests {

  private final KV kv = mock(KV.class);

  private final EtcdDiscoveryProperties properties = new EtcdDiscoveryProperties();

  @Test
  void readsOnlyTheRequestedServiceAndUsesIdsFromTheKey() {
    properties.setPrefix("/生产/services");
    var discovery = discovery();
    String prefix = "/生产/services/user/";
    when(kv.get(eq(ByteSequence.from(prefix, UTF_8)), argThat(option -> option.isPrefix() && !option.isKeysOnly())))
            .thenReturn(response(prefix + "一", """
                    {"serviceId":"wrong", "instanceId":"other", "host":"::1", "port":8443,
                     "secure":true, "metadata":{"zone":"华东", "version":"v1"}}
                    """, prefix + "2", "{\"host\":\"host.local\",\"port\":9000}"))
            .thenReturn(response());

    var instances = discovery.getInstances("user");
    assertThat(instances).hasSize(2);
    var first = instances.get(0);
    assertThat(first.getServiceId()).isEqualTo("user");
    assertThat(first.getInstanceId()).isEqualTo("一");
    assertThat(first.getHost()).isEqualTo("::1");
    assertThat(first.getPort()).isEqualTo(8443);
    assertThat(first.isSecure()).isTrue();
    assertThat(first.getMetadata()).containsEntry("zone", "华东").containsEntry("version", "v1");
    assertThat(instances.get(1).isSecure()).isFalse();
    assertThat(instances.get(1).getMetadata()).isEmpty();
    assertThat(discovery.getInstances("user")).isEmpty();
  }

  @Test
  void instancesReturnsBeforeTheResponseAndObservingItDoesNotRepeatTheRead() throws Exception {
    var pending = new CompletableFuture<GetResponse>();
    var key = ByteSequence.from("/infra/services/orders/", UTF_8);
    when(kv.get(eq(key), any(GetOption.class))).thenReturn(pending);

    var result = discovery().instances("orders");
    assertThat(result.isDone()).isFalse();
    pending.complete(response("/infra/services/orders/node", "{\"host\":\"localhost\",\"port\":8080}").join());
    var instances = result.get(5, TimeUnit.SECONDS);
    assertThat(instances).singleElement().satisfies(instance -> assertThat(instance.getInstanceId()).isEqualTo("node"));
    assertThat(result.getNow()).isSameAs(instances);
    verify(kv).get(eq(key), any(GetOption.class));
  }

  @Test
  void ignoresBrokenInstancesAndNestedKeysWithoutLosingValidSiblings() {
    String prefix = "/infra/services/orders/";
    String valid = "{\"host\":\"localhost\",\"port\":8080}";
    when(kv.get(eq(ByteSequence.from(prefix, UTF_8)), any(GetOption.class))).thenReturn(response(
            prefix, valid, prefix + "child/key", valid, prefix + "bad-json", "{", prefix + "empty", "",
            prefix + "non-text-host", "{\"host\":123,\"port\":8080}", prefix + "empty-object", "{}",
            prefix + "missing-host", "{\"port\":8080}", prefix + "blank-host", "{\"host\":\" \",\"port\":8080}",
            prefix + "no-port", "{\"host\":\"localhost\"}", prefix + "bad-port", "{\"host\":\"x\",\"port\":65536}",
            prefix + "insecure", "{\"host\":\"x\",\"port\":1,\"secure\":\"true\"}",
            prefix + "bad-metadata", "{\"host\":\"x\",\"port\":1,\"metadata\":{\"a\":[]}}",
            prefix + "valid", valid));
    assertThat(discovery().getInstances("orders")).singleElement()
            .satisfies(instance -> assertThat(instance.getInstanceId()).isEqualTo("valid"));
  }

  @Test
  void listsDistinctServicesFromKeysAndProbesWithABoundedRead() throws Exception {
    var prefix = ByteSequence.from("/infra/services/", UTF_8);
    when(kv.get(eq(prefix), argThat(option -> option.isPrefix() && option.isKeysOnly() && option.getLimit() == 0)))
            .thenReturn(response("/infra/services/user/1", "", "/infra/services/user/2", "",
                    "/infra/services/orders/one", "", "/infra/services/orders-v2/one", "",
                    "/infra/services/dir", "", "/infra/services/empty/", "", "/infra/services//one", "",
                    "/infra/services/nested/id/field", ""));
    when(kv.get(eq(prefix), argThat(option -> option.isPrefix() && option.isKeysOnly() && option.getLimit() == 1)))
            .thenReturn(response());

    var discovery = discovery();
    assertThat(discovery.getServices()).containsExactly("user", "orders", "orders-v2");
    assertThat(discovery.services().get(5, TimeUnit.SECONDS)).containsExactly("user", "orders", "orders-v2");
    discovery.probeNow();
    assertThat(discovery.probe().get(5, TimeUnit.SECONDS)).isNull();
  }

  @Test
  void rejectsInvalidPathsAndTimeoutsBeforeReading() {
    var discovery = discovery();
    assertThatIllegalArgumentException().isThrownBy(() -> discovery.getInstances(" "));
    assertThatIllegalArgumentException().isThrownBy(() -> discovery.getInstances("users/other"));
    assertThatIllegalArgumentException().isThrownBy(() -> discovery.instances("users/other"));
    properties.setTimeout(Duration.ZERO);
    assertThatIllegalArgumentException().isThrownBy(this::discovery);
    properties.setTimeout(Duration.ofSeconds(1));
    properties.setPrefix("  ");
    assertThatIllegalArgumentException().isThrownBy(this::discovery);
    verifyNoInteractions(kv);
  }

  @Test
  void distinguishesFailedReadsFromAnEmptyRegistry() {
    var failure = new IllegalStateException("unavailable");
    when(kv.get(any(), any())).thenReturn(CompletableFuture.failedFuture(failure)).thenThrow(failure);
    var discovery = discovery();
    assertThatExceptionOfType(ServiceException.class).isThrownBy(() -> discovery.getInstances("user"))
            .withCause(failure);
    assertThatExceptionOfType(ServiceException.class).isThrownBy(discovery::probeNow).withCause(failure);
  }

  @Test
  void asynchronousLookupsReportBothRequestAndResponseFailures() throws Exception {
    var failure = new IllegalStateException("unavailable");
    when(kv.get(any(), any())).thenReturn(CompletableFuture.failedFuture(new CompletionException(failure)))
            .thenThrow(failure);
    var discovery = discovery();
    var instances = discovery.instances("user");
    var probe = discovery.probe();

    assertThat(instances.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(instances.getCause()).isInstanceOf(ServiceException.class).hasCause(failure);
    assertThat(probe.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(probe.getCause()).isInstanceOf(ServiceException.class).hasCause(failure);
  }

  @Test
  void asynchronousTimeoutFailsTheLookupAndCancelsTheRead() throws Exception {
    var pending = new CompletableFuture<GetResponse>();
    when(kv.get(any(), any())).thenReturn(pending);
    properties.setTimeout(Duration.ofMillis(10));

    var services = discovery().services();
    assertThat(services.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(services.getCause()).isInstanceOf(ServiceException.class).hasCauseInstanceOf(TimeoutException.class);
    assertThatExceptionOfType(CancellationException.class).isThrownBy(() -> pending.get(5, TimeUnit.SECONDS));
  }

  @Test
  void cancellingTheLookupCancelsTheJetcdFuture() {
    var pending = new CompletableFuture<GetResponse>();
    when(kv.get(any(), any())).thenReturn(pending);

    var instances = discovery().instances("orders");
    assertThat(instances.cancel()).isTrue();
    assertThatExceptionOfType(CancellationException.class).isThrownBy(() -> pending.get(5, TimeUnit.SECONDS));
  }

  @Test
  void cancelsTimedOutRead() {
    var pending = new CompletableFuture<GetResponse>();
    when(kv.get(any(), any())).thenReturn(pending);
    properties.setTimeout(Duration.ofMillis(10));
    assertThatExceptionOfType(ServiceException.class).isThrownBy(discovery()::getServices)
            .withCauseInstanceOf(TimeoutException.class);
    assertThat(pending).isCancelled();
  }

  @Test
  void preservesInterruptionAndCancelsTheRead() {
    var pending = new CompletableFuture<GetResponse>();
    when(kv.get(any(), any())).thenReturn(pending);
    var discovery = discovery();
    Thread.currentThread().interrupt();
    try {
      assertThatExceptionOfType(ServiceException.class).isThrownBy(discovery::probeNow)
              .withCauseInstanceOf(InterruptedException.class);
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
      assertThat(pending).isCancelled();
    }
    finally {
      Thread.interrupted();
    }
  }

  private EtcdDiscoveryClient discovery() {
    var client = mock(Client.class);
    when(client.getKVClient()).thenReturn(kv);
    return new EtcdDiscoveryClient(client, properties);
  }

  private static CompletableFuture<GetResponse> response(String... entries) {
    var range = RangeResponse.newBuilder();
    for (int i = 0; i < entries.length; i += 2) {
      range.addKvs(io.etcd.jetcd.api.KeyValue.newBuilder()
              .setKey(ByteString.copyFromUtf8(entries[i])).setValue(ByteString.copyFromUtf8(entries[i + 1])));
    }
    return CompletableFuture.completedFuture(new GetResponse(range.build(), ByteSequence.EMPTY));
  }

}
