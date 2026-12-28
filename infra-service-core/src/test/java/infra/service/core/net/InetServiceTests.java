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

package infra.service.core.net;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.BDDAssertions.then;

/**
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0 2025/8/6 22:16
 */
class InetServiceTests {

  @Test
  public void testGetFirstNonLoopbackHostInfo() {
    InetService inetService = new InetService();
    then(inetService.findFirstNonLoopbackHostInfo()).isNotNull();
  }

  @Test
  public void testGetFirstNonLoopbackAddress() {
    InetService inetService = new InetService();
    then(inetService.findFirstNonLoopbackAddress()).isNotNull();
  }

  @Test
  public void testConvert() throws Exception {
    InetService inetService = new InetService();
    then(inetService.convertAddress(InetAddress.getByName("localhost"))).isNotNull();
  }

  @Test
  public void testHostInfo() {
    InetService inetService = new InetService();
    HostInfo info = inetService.findFirstNonLoopbackHostInfo();
    then(info.getIpAddressAsInt()).isNotNull();
  }

  @Test
  public void testIgnoreInterface() {
    InetService inetService = inetService(List.of("docker0", "veth.*"), false, List.of());

    then(inetService.ignoreInterface("docker0")).isTrue().as("docker0 not ignored");
    then(inetService.ignoreInterface("vethAQI2QT")).as("vethAQI2QT0 not ignored").isTrue();
    then(inetService.ignoreInterface("docker1")).as("docker1 ignored").isFalse();
  }

  @Test
  public void testDefaultIgnoreInterface() {
    InetService inetService = new InetService();
    then(inetService.ignoreInterface("docker0")).as("docker0 ignored").isFalse();
  }

  @Test
  public void testSiteLocalAddresses() throws Exception {
    InetService inetService = inetService(List.of(), true, List.of());
    then(inetService.isPreferredAddress(InetAddress.getByName("192.168.0.1"))).isTrue();
    then(inetService.isPreferredAddress(InetAddress.getByName("5.5.8.1"))).isFalse();
  }

  @Test
  public void testPreferredNetworksRegex() throws Exception {
    InetService inetService = inetService(List.of(), false, List.of("192.168.*", "10.0.*"));
    then(inetService.isPreferredAddress(InetAddress.getByName("192.168.0.1"))).isTrue();
    then(inetService.isPreferredAddress(InetAddress.getByName("5.5.8.1"))).isFalse();
    then(inetService.isPreferredAddress(InetAddress.getByName("10.0.10.1"))).isTrue();
    then(inetService.isPreferredAddress(InetAddress.getByName("10.255.10.1"))).isFalse();
  }

  @Test
  public void testPreferredNetworksSimple() throws Exception {
    InetService inetService = inetService(List.of(), false, List.of("192", "10.0"));
    then(inetService.isPreferredAddress(InetAddress.getByName("192.168.0.1"))).isTrue();
    then(inetService.isPreferredAddress(InetAddress.getByName("5.5.8.1"))).isFalse();
    then(inetService.isPreferredAddress(InetAddress.getByName("10.255.10.1"))).isFalse();
    then(inetService.isPreferredAddress(InetAddress.getByName("10.0.10.1"))).isTrue();
  }

  @Test
  public void testPreferredNetworksListIsEmpty() throws Exception {
    InetService inetService = new InetService();
    then(inetService.isPreferredAddress(InetAddress.getByName("192.168.0.1"))).isTrue();
    then(inetService.isPreferredAddress(InetAddress.getByName("5.5.8.1"))).isTrue();
    then(inetService.isPreferredAddress(InetAddress.getByName("10.255.10.1"))).isTrue();
    then(inetService.isPreferredAddress(InetAddress.getByName("10.0.10.1"))).isTrue();
  }

  private InetService inetService(List<String> ignored, boolean siteLocal, List<String> preferred) {
    return new InetService(new HostInfo("localhost", "127.0.0.1"), Duration.ofSeconds(4), ignored, siteLocal, preferred);
  }

}
