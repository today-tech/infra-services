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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import infra.app.Application;
import infra.service.core.net.InetService;
import infra.service.registration.AutoServiceRegistrationProperties;
import infra.test.context.runner.ApplicationContextRunner;
import infra.test.context.runner.AutoConfigurations;
import infra.test.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
class InetServiceConfigurationTests {

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(AutoServiceRegistrationAutoConfiguration.class));

  @Test
  void registrationBindsAddressSelectionWithoutPublishingHostInfo() {
    runner.withPropertyValues("infra.service.inet.timeout=2", "infra.service.inet.preferred-networks[0]=192.168")
            .run(context -> {
              assertThat(context).hasNotFailed().hasSingleBean(InetService.class);
              var properties = context.getBean(InetProperties.class);
              assertThat(properties.getTimeout()).isEqualTo(Duration.ofSeconds(2));
              assertThat(properties.getPreferredNetworks()).containsExactly("192.168");
              assertThat(properties.isHostInfoEnabled()).isFalse();
              assertThat(context.getEnvironment().getPropertySources().contains("infraAppHostInfo")).isFalse();
            });
  }

  @ParameterizedTest
  @ValueSource(strings = { "false", "off" })
  void disabledRegistrationSkipsAddressConfiguration(String enabled) {
    runner.withPropertyValues("infra.service.registration.enabled=" + enabled)
            .run(context -> assertThat(context).hasNotFailed()
                    .doesNotHaveBean(AutoServiceRegistrationProperties.class)
                    .doesNotHaveBean(InetProperties.class).doesNotHaveBean(InetService.class));
  }

  @Test
  void keepsApplicationProvidedInetService() {
    var service = new InetService();
    runner.withBean(InetService.class, () -> service).run(context -> {
      assertThat(context).hasNotFailed().hasSingleBean(InetService.class);
      assertThat(context.getBean(InetService.class)).isSameAs(service);
    });
  }

  @Test
  void hostInfoIsOptInAndPreservesApplicationOverrides() {
    var processor = new HostInfoEnvironmentPostProcessor();
    var environment = new MockEnvironment();
    var application = new Application(InetServiceConfigurationTests.class);
    processor.postProcessEnvironment(environment, application);
    assertThat(environment.getPropertySources().contains("infraAppHostInfo")).isFalse();

    environment.withProperty("infra.service.inet.host-info-enabled", "true")
            .withProperty("infra.app.hostname", "configured-host");
    processor.postProcessEnvironment(environment, application);
    assertThat(environment.getProperty("infra.app.hostname")).isEqualTo("configured-host");
    assertThat(environment.getProperty("infra.app.ip-address")).isNotBlank();
  }

}
