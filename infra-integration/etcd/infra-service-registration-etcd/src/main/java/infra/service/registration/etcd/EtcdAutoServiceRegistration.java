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

import java.util.List;

import infra.service.provider.ServicesProvider;
import infra.service.registration.AbstractAutoServiceRegistration;
import infra.service.registration.RegistrationFactory;
import infra.service.registration.RegistrationLifecycle;
import infra.service.registration.ServiceRegistry;

/**
 * Publishes exported services after the provider binds and withdraws them before shutdown.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
public final class EtcdAutoServiceRegistration
        extends AbstractAutoServiceRegistration<EtcdRegistration, EtcdServiceRegistry.Status> {

  private final RegistrationFactory<EtcdRegistration> factory;

  private final EtcdRegistrationProperties properties;

  public EtcdAutoServiceRegistration(ServiceRegistry<EtcdRegistration, EtcdServiceRegistry.Status> registry,
          ServicesProvider services, RegistrationFactory<EtcdRegistration> factory,
          EtcdRegistrationProperties properties, List<RegistrationLifecycle<EtcdRegistration>> lifecycles) {
    super(registry, lifecycles, services);
    this.factory = factory;
    this.properties = properties;
  }

  @Override
  protected Object getConfiguration() {
    return properties;
  }

  @Override
  protected boolean isEnabled() {
    return properties.isEnabled();
  }

  @Override
  protected RegistrationFactory<EtcdRegistration> getRegistrationFactory() {
    return factory;
  }

}
