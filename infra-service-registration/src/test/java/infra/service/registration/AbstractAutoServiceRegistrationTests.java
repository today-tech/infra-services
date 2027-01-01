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

package infra.service.registration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import infra.context.ApplicationContext;
import infra.service.api.ServiceMetadata;
import infra.service.core.Registration;
import infra.service.provider.ServicesProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
@SuppressWarnings("unchecked")
class AbstractAutoServiceRegistrationTests {

  private final ServiceRegistry<Registration, String> registry = mock(ServiceRegistry.class);

  private final ServicesProvider services = mock(ServicesProvider.class);

  private final RegistrationLifecycle<Registration> callback = mock(RegistrationLifecycle.class);

  private final Registration first = mock(Registration.class);

  private final Registration second = mock(Registration.class);

  private final AbstractAutoServiceRegistration<Registration, String> lifecycle =
          new AbstractAutoServiceRegistration<>(registry, List.of(), services) {

            @Override
            protected Object getConfiguration() {
              return this;
            }

            @Override
            protected boolean isEnabled() {
              return true;
            }

            @Override
            protected RegistrationFactory<Registration> getRegistrationFactory() {
              return metadata -> metadata.getId().equals("a") ? first : second;
            }
          };

  @BeforeEach
  void prepare() {
    lifecycle.setApplicationContext(mock(ApplicationContext.class));
    lifecycle.addRegistrationLifecycle(callback);
    when(services.getServices()).thenReturn(List.of(new ServiceMetadata("a", null, List.of()),
            new ServiceMetadata("b", null, List.of())));
  }

  @Test
  void withdrawsAllServicesBeforeClosingOnceAndRestartsWithFreshRegistrations() {
    lifecycle.start();
    lifecycle.start();
    assertThat(lifecycle.isRunning()).isTrue();
    lifecycle.stop();
    lifecycle.stop();
    assertThat(lifecycle.isRunning()).isFalse();
    when(services.getServices()).thenReturn(List.of(new ServiceMetadata("b", null, List.of())));
    lifecycle.start();
    lifecycle.stop();
    var order = inOrder(registry);
    order.verify(registry).register(first);
    order.verify(registry).register(second);
    order.verify(registry).unregister(first);
    order.verify(registry).unregister(second);
    order.verify(registry).close();
    order.verify(registry).register(second);
    order.verify(registry).unregister(second);
    order.verify(registry).close();
    verifyNoMoreInteractions(registry);
  }

  @Test
  void failedRegistrationRollsBackOnlySuccessfulWrites() {
    doThrow(new IllegalStateException("unavailable")).when(registry).register(second);
    assertThatIllegalStateException().isThrownBy(lifecycle::start).withMessage("unavailable");
    assertThat(lifecycle.isRunning()).isFalse();
    verify(registry).unregister(first);
    verify(registry, never()).unregister(second);
    verify(registry).close();
  }

  @Test
  void rollsBackEvenWhenPostRegistrationCallbackFailsAndCleanupHasErrors() {
    doThrow(new IllegalStateException("callback")).when(callback).postProcessAfterStartRegister(second);
    doThrow(new IllegalStateException("cleanup")).when(callback).postProcessBeforeStopRegister(first);
    doThrow(new IllegalStateException("offline")).when(registry).unregister(first);
    assertThatIllegalStateException().isThrownBy(lifecycle::start).withMessage("callback");
    verify(registry).unregister(first);
    verify(registry).unregister(second);
    verify(callback).postProcessAfterStopRegister(second);
    verify(registry).close();
  }

}
