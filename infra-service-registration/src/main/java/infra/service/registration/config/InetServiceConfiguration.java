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

package infra.service.registration.config;

import infra.context.annotation.Configuration;
import infra.context.condition.ConditionalOnMissingBean;
import infra.context.properties.EnableConfigurationProperties;
import infra.service.core.net.InetService;
import infra.stereotype.Component;

/**
 * Provides local address resolution for all enabled registration adapters.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(InetProperties.class)
public final class InetServiceConfiguration {

  @Component
  @ConditionalOnMissingBean
  public static InetService inetService(InetProperties properties) {
    return properties.createInetService();
  }

}
