# TODAY INFRA Services CHANGELOG

## 未发布

- `DiscoveryClient` 新增 `instances(serviceId)`、`services()`，并将 `probe()` 改为异步探测，三者均返回 `infra.util.concurrent.Future`。原有同步查询方法保持不变。
- **不兼容变更**：原 `void probe()` 更名为 `void probeNow()`。需要等待探测结果的调用方和覆写同步探测的实现请改用 `probeNow()` 并重新编译。直接忽略 `probe()` 返回值将无法获知异步探测失败。

