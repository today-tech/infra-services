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

package infra.service.registration.etcd.config;

import infra.beans.factory.ObjectProvider;
import infra.context.annotation.Import;
import infra.context.annotation.config.DisableDIAutoConfiguration;
import infra.context.condition.ConditionalOnBean;
import infra.context.condition.ConditionalOnBooleanProperty;
import infra.context.condition.ConditionalOnMissingBean;
import infra.context.properties.ConfigurationProperties;
import infra.context.properties.EnableConfigurationProperties;
import infra.core.env.ConfigurableEnvironment;
import infra.service.core.net.InetService;
import infra.service.etcd.EtcdProperties;
import infra.service.etcd.config.EtcdClientConfiguration;
import infra.service.provider.ServiceProviderServer;
import infra.service.provider.ServicesProvider;
import infra.service.provider.config.ServiceProviderAutoConfiguration;
import infra.service.registration.RegistrationLifecycle;
import infra.service.registration.config.AutoServiceRegistrationAutoConfiguration;
import infra.service.registration.config.InetServiceConfiguration;
import infra.service.registration.etcd.EtcdAutoServiceRegistration;
import infra.service.registration.etcd.EtcdRegistration;
import infra.service.registration.etcd.EtcdRegistrationFactory;
import infra.service.registration.etcd.EtcdRegistrationProperties;
import infra.service.registration.etcd.EtcdServiceRegistry;
import infra.stereotype.Component;
import io.etcd.jetcd.Client;

/**
 * Opt-in etcd registration for an application exposing local services.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
@DisableDIAutoConfiguration(after = ServiceProviderAutoConfiguration.class,
        before = AutoServiceRegistrationAutoConfiguration.class)
@ConditionalOnBooleanProperty(name = "infra.service.registration.enabled", matchIfMissing = true)
@ConditionalOnBooleanProperty(name = "infra.service.registration.etcd.enabled")
@ConditionalOnMissingBean(EtcdAutoServiceRegistration.class)
@EnableConfigurationProperties
@Import({ EtcdClientConfiguration.class, InetServiceConfiguration.class })
public final class EtcdRegistrationAutoConfiguration {

  @Component
  @ConfigurationProperties("infra.service.registration.etcd")
  public static EtcdRegistrationProperties etcdRegistrationProperties(ConfigurableEnvironment environment) {
    return EtcdProperties.withDefaults(new EtcdRegistrationProperties(), environment);
  }

  @Component(destroyMethod = "close")
  @ConditionalOnMissingBean
  public static EtcdServiceRegistry etcdServiceRegistry(Client client, EtcdRegistrationProperties properties) {
    return new EtcdServiceRegistry(client, properties);
  }

  @Component
  @ConditionalOnMissingBean
  @ConditionalOnBean(ServiceProviderServer.class)
  public static EtcdRegistrationFactory etcdRegistrationFactory(ServiceProviderServer server,
          InetService inetService, EtcdRegistrationProperties properties) {
    return new EtcdRegistrationFactory(server, inetService, properties);
  }

  @Component
  @ConditionalOnBean({ ServicesProvider.class, EtcdRegistrationFactory.class })
  public static EtcdAutoServiceRegistration etcdAutoServiceRegistration(EtcdServiceRegistry registry,
          ServicesProvider services, EtcdRegistrationFactory factory, EtcdRegistrationProperties properties,
          ObjectProvider<RegistrationLifecycle<EtcdRegistration>> lifecycles) {
    return new EtcdAutoServiceRegistration(registry, services, factory, properties, lifecycles.orderedList());
  }

}
