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

package infra.service.provider;

import org.jspecify.annotations.Nullable;

import java.net.InetSocketAddress;

import infra.context.SmartLifecycle;
import infra.logging.Logger;
import infra.logging.LoggerFactory;
import infra.service.remoting.Channel;
import infra.service.remoting.ChannelAcceptor;
import infra.service.remoting.Closeable;
import infra.service.remoting.ConnectionSetupPayload;
import infra.service.remoting.core.RemotingServer;
import infra.service.remoting.core.Resume;
import infra.service.remoting.frame.decoder.PayloadDecoder;
import reactor.core.publisher.Mono;

/**
 * The {@code ServiceProviderServer} is responsible for starting and managing the lifecycle of a service provider.
 * It implements {@link SmartLifecycle} to handle startup and shutdown processes, and {@link ChannelAcceptor}
 * to accept incoming connections and configure the communication channel with the appropriate handler.
 * <p>
 * This server utilizes a {@link ServiceChannelHandler} to process channels and relies on a
 * {@link ServerTransportFactory} to create the underlying transport mechanism. It also supports optional
 * session resumption via the {@link Resume} component.
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/21 22:25
 */
public class ServiceProviderServer implements SmartLifecycle, ChannelAcceptor {

  private static final Logger log = LoggerFactory.getLogger(ServiceProviderServer.class);

  private final ServiceServerProperties properties;

  private final ServiceChannelHandler channelHandler;

  private final ServerTransportFactory<? extends Closeable> serverTransportFactory;

  @Nullable
  private final Resume resume;

  @Nullable
  private volatile Closeable serverCloseable;

  private volatile @Nullable InetSocketAddress boundAddress;

  public ServiceProviderServer(ServiceServerProperties properties, @Nullable Resume resume,
          ServiceChannelHandler channelHandler, ServerTransportFactory<? extends Closeable> serverTransportFactory) {
    this.properties = properties;
    this.resume = resume;
    this.channelHandler = channelHandler;
    this.serverTransportFactory = serverTransportFactory;
  }

  @Override
  public int getPhase() {
    return DEFAULT_PHASE - 1;
  }

  @Override
  public synchronized void start() {
    if (!isRunning()) {
      bind(serverTransportFactory);
    }
  }

  private <T extends Closeable> void bind(ServerTransportFactory<T> factory) {
    T server = RemotingServer.create(this)
            .resume(resume)
            .payloadDecoder(PayloadDecoder.ZERO_COPY)
            .fragment(properties.getMaxTransmissionUnit().toBytesInt())
            .maxTimeToFirstFrame(properties.getMaxTimeToFirstFrame())
            .maxInboundPayloadSize(properties.getMaxInboundPayloadSize().toBytesInt())
            .bindNow(factory.createTransport());

    try {
      boundAddress = factory.getBoundAddress(server);
      serverCloseable = server;
    }
    catch (RuntimeException | Error ex) {
      server.dispose();
      throw ex;
    }
    log.info("Service provider server started on port: {}",
            boundAddress != null ? boundAddress.getPort() : properties.getPort());
  }

  /**
   * Return the bound network address while running if the transport exposes one.
   */
  public @Nullable InetSocketAddress getBoundAddress() {
    return boundAddress;
  }

  @Override
  public synchronized void stop() {
    if (serverCloseable != null) {
      boundAddress = null;
      serverCloseable.dispose();
      serverCloseable = null;
    }
  }

  @Override
  public boolean isRunning() {
    return serverCloseable != null;
  }

  @Override
  public boolean isPausable() {
    return false;
  }

  @Override
  public Mono<Channel> accept(ConnectionSetupPayload setup, Channel channel) {
    return Mono.just(channelHandler);
  }

}
