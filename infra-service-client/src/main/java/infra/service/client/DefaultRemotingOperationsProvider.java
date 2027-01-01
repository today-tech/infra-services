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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import infra.core.FutureMono;
import infra.logging.Logger;
import infra.logging.LoggerFactory;
import infra.service.api.ServiceMethod;
import infra.service.core.ServiceException;
import infra.service.core.ServiceInstance;
import infra.service.discovery.DiscoveryClient;
import infra.service.remoting.RemotingOperations;
import infra.service.remoting.core.RemotingClient;
import infra.service.remoting.lb.LoadBalanceTarget;
import infra.service.remoting.transport.netty.client.TcpClientTransport;
import infra.util.Assert;
import infra.util.concurrent.Future;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Default implementation of {@link RemotingOperationsProvider} that provides remoting operations
 * based on service discovery. It maintains a cache of {@link RemotingClient} instances keyed by
 * service ID and periodically refreshes the list of available service instances for load balancing.
 * <p>
 * Each refresh starts an asynchronous lookup. Cancellation or a {@link ServiceException}
 * leaves the last targets in place until a successful refresh, including an empty result.
 * Close this provider to stop polling and dispose the cached clients.
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/10 22:08
 */
public class DefaultRemotingOperationsProvider implements RemotingOperationsProvider, AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(DefaultRemotingOperationsProvider.class);

  private final DiscoveryClient discoveryClient;

  private final ConcurrentHashMap<String, RemotingClient> remotingClientMap = new ConcurrentHashMap<>();

  private Duration discoveryPeriod = Duration.ofSeconds(10);

  private boolean closed;

  public DefaultRemotingOperationsProvider(DiscoveryClient discoveryClient) {
    this.discoveryClient = discoveryClient;
  }

  /**
   * Set the refresh period for subsequently created clients. A tick is skipped
   * if the previous lookup is still in progress.
   */
  public void setDiscoveryPeriod(Duration discoveryPeriod) {
    this.discoveryPeriod = discoveryPeriod;
  }

  @Override
  public RemotingOperations getRemotingOperations(ServiceMethod serviceMethod) {
    return getRemotingOperations(serviceMethod.getServiceId());
  }

  public RemotingOperations getRemotingOperations(String serviceId) {
    RemotingClient client = remotingClientMap.get(serviceId);
    if (client != null) {
      return client;
    }
    synchronized (this) {
      Assert.state(!closed, "Remoting operations provider is closed");
      return remotingClientMap.computeIfAbsent(serviceId, name -> RemotingClient.forLoadBalance(discoverTargets(name))
              .weightedLoadBalanceStrategy()
              .build());
    }
  }

  private Flux<List<LoadBalanceTarget>> discoverTargets(String serviceId) {
    // Complete the tick without emitting targets if the discovery client cancels the lookup.
    var lookup = FutureMono.deferFuture(() -> discoveryClient.instances(serviceId).switchIfCancelled(Future.ok()))
            .onErrorResume(ServiceException.class, ex -> {
              log.warn("Failed to refresh instances for service '" + serviceId + "'", ex);
              return Mono.empty();
            });
    return Flux.interval(Duration.ZERO, discoveryPeriod)
            .onBackpressureDrop()
            .concatMap(tick -> lookup, 0)
            .map(instances -> {
              var targets = new ArrayList<LoadBalanceTarget>(instances.size());
              for (ServiceInstance instance : instances) {
                // The pool reuses a connection by key even when its transport has changed.
                String host = instance.getHost();
                int port = instance.getPort();
                String key = instance.getInstanceId() + "@" + host + ":" + port;
                targets.add(LoadBalanceTarget.of(key, TcpClientTransport.create(host, port)));
              }
              return targets;
            });
  }

  @Override
  public synchronized void close() {
    closed = true;
    remotingClientMap.values().forEach(RemotingClient::dispose);
    remotingClientMap.clear();
  }

}
