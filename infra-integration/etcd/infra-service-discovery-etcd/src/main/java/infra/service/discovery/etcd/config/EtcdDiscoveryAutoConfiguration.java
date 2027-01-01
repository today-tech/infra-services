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

package infra.service.discovery.etcd.config;

import infra.context.annotation.Import;
import infra.context.annotation.config.DisableDIAutoConfiguration;
import infra.context.condition.ConditionalOnBooleanProperty;
import infra.context.condition.ConditionalOnMissingBean;
import infra.context.properties.ConfigurationProperties;
import infra.context.properties.EnableConfigurationProperties;
import infra.core.env.ConfigurableEnvironment;
import infra.service.discovery.annotation.ConditionalOnDiscoveryEnabled;
import infra.service.discovery.config.DiscoveryClientAutoConfiguration;
import infra.service.discovery.etcd.EtcdDiscoveryClient;
import infra.service.discovery.etcd.EtcdDiscoveryProperties;
import infra.service.etcd.EtcdProperties;
import infra.service.etcd.config.EtcdClientConfiguration;
import infra.stereotype.Component;
import io.etcd.jetcd.Client;

/**
 * Contributes etcd to composite discovery only when explicitly enabled.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/27
 */
@DisableDIAutoConfiguration(before = DiscoveryClientAutoConfiguration.class)
@ConditionalOnDiscoveryEnabled
@ConditionalOnBooleanProperty(name = "infra.service.discovery.etcd.enabled")
@ConditionalOnMissingBean(EtcdDiscoveryClient.class)
@EnableConfigurationProperties
@Import(EtcdClientConfiguration.class)
public final class EtcdDiscoveryAutoConfiguration {

  @Component
  @ConfigurationProperties("infra.service.discovery.etcd")
  public static EtcdDiscoveryProperties etcdDiscoveryProperties(ConfigurableEnvironment environment) {
    return EtcdProperties.withDefaults(new EtcdDiscoveryProperties(), environment);
  }

  @Component
  public static EtcdDiscoveryClient etcdDiscoveryClient(Client client, EtcdDiscoveryProperties properties) {
    return new EtcdDiscoveryClient(client, properties);
  }

}
