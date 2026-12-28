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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import infra.logging.Logger;
import infra.logging.LoggerFactory;
import infra.service.core.ServiceException;
import infra.service.core.ServiceInstance;
import infra.service.discovery.DiscoveryClient;
import infra.service.etcd.EtcdServiceInstances;
import infra.util.Assert;
import io.etcd.jetcd.ByteSequence;
import io.etcd.jetcd.Client;
import io.etcd.jetcd.KeyValue;
import io.etcd.jetcd.kv.GetResponse;
import io.etcd.jetcd.options.GetOption;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Reads {@code <prefix>/<serviceId>/<instanceId>} keys from etcd v3. Each
 * lookup waits for one prefix read on the calling thread. An empty range
 * yields an empty list; a failed read raises a {@link ServiceException}.
 * The caller owns the supplied jetcd client and must close it after use.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/27
 */
public final class EtcdDiscoveryClient implements DiscoveryClient {

  private static final Logger log = LoggerFactory.getLogger(EtcdDiscoveryClient.class);

  private static final GetOption INSTANCES = GetOption.builder().isPrefix(true).build();

  private static final GetOption SERVICES = GetOption.builder().isPrefix(true).withKeysOnly(true).build();

  private static final GetOption PROBE = GetOption.builder().isPrefix(true).withKeysOnly(true).withLimit(1).build();

  private final Client client;

  private final String prefix;

  private final long timeoutMillis;

  private final int order;

  public EtcdDiscoveryClient(Client client, EtcdDiscoveryProperties properties) {
    Assert.notNull(client, "Client is required");
    Assert.notNull(properties, "EtcdDiscoveryProperties are required");
    this.client = client;
    this.prefix = EtcdServiceInstances.prefix(properties.getPrefix());
    this.timeoutMillis = properties.getTimeout().toMillis();
    Assert.isTrue(timeoutMillis > 0, "etcd discovery timeout must be at least 1ms");
    this.order = properties.getOrder();
  }

  @Override
  public String getDescription() {
    return "etcd v3 Discovery Client";
  }

  @Override
  public int getOrder() {
    return order;
  }

  @Override
  public List<ServiceInstance> getInstances(String serviceId) {
    String directory = prefix + EtcdServiceInstances.segment(serviceId) + "/";
    var instances = new ArrayList<ServiceInstance>();
    for (KeyValue entry : read(directory, INSTANCES)) {
      String key = entry.getKey().toString(UTF_8);
      if (!key.startsWith(directory)) {
        continue;
      }
      String instanceId = key.substring(directory.length());
      if (instanceId.isBlank() || instanceId.indexOf('/') >= 0) {
        continue;
      }
      try {
        instances.add(EtcdServiceInstances.decode(serviceId, instanceId, entry.getValue()));
      }
      catch (IllegalArgumentException ex) {
        log.warn("Ignoring invalid etcd service instance at key '{}'", key);
      }
    }
    return instances;
  }

  @Override
  public List<String> getServices() {
    var services = new LinkedHashSet<String>();
    for (KeyValue entry : read(prefix, SERVICES)) {
      String key = entry.getKey().toString(UTF_8);
      if (!key.startsWith(prefix)) {
        continue;
      }
      String[] segments = key.substring(prefix.length()).split("/", 3);
      if (segments.length == 2 && !segments[0].isBlank() && !segments[1].isBlank()) {
        services.add(segments[0]);
      }
    }
    return List.copyOf(services);
  }

  @Override
  public void probe() {
    read(prefix, PROBE);
  }

  private List<KeyValue> read(String directory, GetOption option) {
    CompletableFuture<GetResponse> response = null;
    try {
      response = client.getKVClient().get(ByteSequence.from(directory, UTF_8), option);
      return response.get(timeoutMillis, TimeUnit.MILLISECONDS).getKvs();
    }
    catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new ServiceException("Interrupted while reading etcd discovery keys", ex);
    }
    catch (TimeoutException ex) {
      throw new ServiceException("etcd discovery timed out after " + timeoutMillis + "ms", ex);
    }
    catch (ExecutionException ex) {
      throw new ServiceException("Failed to read etcd discovery keys", ex.getCause());
    }
    catch (RuntimeException ex) {
      throw new ServiceException("Failed to read etcd discovery keys", ex);
    }
    finally {
      if (response != null && !response.isDone()) {
        response.cancel(true);
      }
    }
  }

}
