# TODAY INFRA Services CHANGELOG

## 未发布

- 新增 `AggregatingDiscoveryClient`，可显式合并多个发现来源的实例，按主机名和端口去重。默认的 `CompositeDiscoveryClient` 仍返回首个非空实例列表。两者的 `getDiscoveryClients()` 均返回不可修改的列表。
- `DiscoveryClient` 新增 `instances(serviceId)`、`services()`，并将 `probe()` 改为异步探测，三者均返回 `infra.util.concurrent.Future`。原有同步查询方法保持不变。
- **不兼容变更**：原 `void probe()` 更名为 `void probeNow()`。需要等待探测结果的调用方和覆写同步探测的实现请改用 `probeNow()` 并重新编译。直接忽略 `probe()` 返回值将无法获知异步探测失败。

