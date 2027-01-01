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

import java.net.InetSocketAddress;

import infra.service.api.ServiceMetadata;
import infra.service.core.net.InetService;
import infra.service.provider.ServiceProviderServer;
import infra.service.registration.RegistrationFactory;
import infra.util.Assert;

/**
 * Resolves the advertised address after the provider has bound its transport.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
public class EtcdRegistrationFactory implements RegistrationFactory<EtcdRegistration> {

  private final ServiceProviderServer server;

  private final InetService inetService;

  private final EtcdRegistrationProperties properties;

  public EtcdRegistrationFactory(ServiceProviderServer server, InetService inetService,
          EtcdRegistrationProperties properties) {
    this.server = server;
    this.inetService = inetService;
    this.properties = properties;
  }

  @Override
  public EtcdRegistration createRegistration(ServiceMetadata service) {
    Assert.state(server.isRunning(), "Service provider must be running before registration");
    InetSocketAddress address = server.getBoundAddress();
    String host = properties.getHost();
    if (host == null) {
      if (address == null || (address.getAddress() != null && address.getAddress().isAnyLocalAddress())) {
        host = inetService.findFirstNonLoopbackHostInfo().getIpAddress();
      }
      else {
        host = address.getHostString();
      }
    }
    Integer port = properties.getPort();
    if (port == null) {
      Assert.state(address != null,
              "Transport does not expose a bound address; configure infra.service.registration.etcd.port");
      port = address.getPort();
    }
    String id = properties.getInstanceId();
    if (id == null) {
      id = host + ":" + port + ":" + service.getId();
    }
    var registration = new EtcdRegistration(id, service.getId(), host, port, properties.isSecure());
    var metadata = registration.getMetadata();
    metadata.putAll(service.getProperties());
    if (service.getVersion() != null) {
      metadata.put("version", service.getVersion());
    }
    metadata.putAll(properties.getMetadata());
    return registration;
  }

}
