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

package infra.service.etcd;

import java.util.LinkedHashMap;
import java.util.Map;

import infra.service.core.DefaultServiceInstance;
import infra.service.core.ServiceInstance;
import infra.util.Assert;
import infra.util.StringUtils;
import io.etcd.jetcd.ByteSequence;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shared key layout and JSON representation of an etcd service instance.
 * Service and instance IDs always come from the key.
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 1.0 2026/12/28
 */
public final class EtcdServiceInstances {

  private EtcdServiceInstances() {
  }

  public static String prefix(String prefix) {
    Assert.hasText(prefix, "etcd service prefix is required");
    return prefix.endsWith("/") ? prefix : prefix + "/";
  }

  public static String segment(String id) {
    Assert.hasText(id, "Service and instance IDs must not be blank");
    Assert.isTrue(id.indexOf('/') < 0, "Service and instance IDs must be single key segments");
    return id;
  }

  public static ByteSequence encode(ServiceInstance instance) {
    validateAddress(instance.getHost(), instance.getPort());
    return ByteSequence.from(JsonMapper.shared().writeValueAsBytes(Map.of(
            "host", instance.getHost(), "port", instance.getPort(), "secure", instance.isSecure(),
            "metadata", Map.copyOf(instance.getMetadata()))));
  }

  public static ServiceInstance decode(String serviceId, String instanceId, ByteSequence value) {
    JsonNode data;
    try {
      data = JsonMapper.shared().readTree(value.getBytes());
    }
    catch (JacksonException ex) {
      throw new IllegalArgumentException("Invalid etcd instance JSON", ex);
    }
    String host = data.path("host").stringValue("");
    JsonNode port = data.path("port");
    Assert.isTrue(port.isInt(), "Invalid port");
    validateAddress(host, port.intValue());
    JsonNode secure = data.path("secure");
    Assert.isTrue(secure.isMissingNode() || secure.isBoolean(), "Invalid secure flag");
    JsonNode metadata = data.path("metadata");
    Assert.isTrue(metadata.isMissingNode() || metadata.isObject(), "Invalid metadata");
    var attributes = new LinkedHashMap<String, String>();
    for (var entry : metadata.properties()) {
      Assert.isTrue(entry.getValue().isString(), "Invalid metadata value");
      attributes.put(entry.getKey(), entry.getValue().stringValue());
    }
    return new DefaultServiceInstance(instanceId, serviceId, host, port.intValue(), secure.booleanValue(false), attributes);
  }

  private static void validateAddress(String host, int port) {
    Assert.hasText(host, "Host is required");
    Assert.isTrue(!StringUtils.containsWhitespace(host) && host.indexOf('/') < 0, "Invalid host");
    Assert.isTrue(port > 0 && port <= 65535, "Invalid port");
  }

}
