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

import infra.service.core.DefaultServiceInstance;
import infra.service.core.Registration;

/**
 * An instance advertised under its service and instance IDs. Customize the
 * address and metadata before registration and keep both IDs stable afterwards.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
public final class EtcdRegistration extends DefaultServiceInstance implements Registration {

  public EtcdRegistration(String instanceId, String serviceId, String host, int port, boolean secure) {
    super(instanceId, serviceId, host, port, secure);
  }

}
