# etcd v3 服务发现

`infra-service-discovery-etcd` 通过 jetcd 实现 `DiscoveryClient`，按前缀读取实例。应用可以单独使用发现接口，也可以将它加入已有的 RPC 客户端。提供端可通过 [etcd 注册模块](../infra-service-registration-etcd/README.md) 登记实例、续租和注销。

## 接入

```groovy
dependencies {
  implementation platform("cn.infra-tech:infra-service-dependencies:$infraServiceVersion")
  implementation "cn.infra-tech:infra-service-discovery-etcd"
}
```

在 `application.yaml` 中显式启用：

```yaml
infra:
  service:
    etcd:
      endpoints:
        - http://127.0.0.1:2379
      prefix: /infra/services/
      timeout: 3s
    discovery:
      etcd:
        enabled: true
        order: 0
```

除了 `enabled`，示例使用默认值。`infra.service.discovery.enabled=false` 会关闭包括 etcd 在内的发现自动配置。仅关闭 etcd 时设置 `infra.service.discovery.etcd.enabled=false`。

已有的 `infra.service.discovery.etcd.endpoints`、`prefix`、`timeout`、`username` 和 `password` 仍可覆盖共享默认值。注册与发现同时开启时建议统一配置 `infra.service.etcd.*`，两端会复用同一个客户端。自动创建客户端时，如果连接地址、超时或认证设置有冲突，应用启动会失败。

`endpoints` 可以配置同一集群的多个地址，统一使用 `http` 或 `https`。HTTPS 使用默认信任库。需要认证时使用 HTTPS，并通过环境变量或密钥管理系统同时提供 `username` 和 `password`。生产环境建议只授予实例前缀的读取权限。

应用可以提供一个 `io.etcd.jetcd.Client` Bean，例如配置私有 CA 或客户端证书。此时连接和认证由该 Bean 管理，适配器仍使用 `prefix`、`timeout` 和 `order`。自动配置创建的 jetcd 客户端随应用上下文关闭。手动构造 `EtcdDiscoveryClient` 时，由传入客户端的一方负责关闭它。

## 写入一条实例记录

键使用 UTF-8，格式为 `<prefix>/<serviceId>/<instanceId>`。前缀末尾的 `/` 可以省略，两个 ID 均为非空的单个路径段。服务 ID 应与调用方服务描述中的 `service.id` 一致。

```sh
etcdctl put /infra/services/user-service/node-1 \
  '{"host":"127.0.0.1","port":9001,"secure":false,"metadata":{"zone":"east","version":"v1"}}'
```

值为 JSON 对象。`host` 和 `port` 必填，端口范围为 1–65535。`secure` 默认为 `false`，`metadata` 是可选的字符串键值对。两个 ID 均取自键。`secure` 只描述实例，默认 RPC 客户端的 TCP 连接不会据此启用 TLS。

注入 `DiscoveryClient` 后，调用 `getInstances("user-service")` 即可读取实例。删除测试记录：

```sh
etcdctl del /infra/services/user-service/node-1
```

示例中的键会一直存在，直到手动删除。生产环境应由写入方将实例键绑定到租约并续期，使失联实例过期后自动消失。

## 查询与刷新

| 操作 | 异步调用，返回 `infra.util.concurrent.Future` | 同步调用，等待查询完成 |
| --- | --- | --- |
| 查询实例 | `instances(serviceId)` | `getInstances(serviceId)` |
| 列出服务 ID | `services()` | `getServices()` |
| 探测注册中心 | `probe()` | `probeNow()` |

每次调用发起一次前缀读取，适配器不维护本地缓存或 Watch。异步调用直接使用 jetcd 的异步读取能力，重复观察同一个 `Future` 不会再次查询。超时或主动取消时，适配器会请求取消 jetcd 返回的 Future；底层 gRPC 调用仍可能持续到截止时间。

- 查询实例时只读取该服务目录下的直接子键。无效 JSON、地址或元数据会导致该条记录被跳过，其他有效实例仍可用。
- 列出服务时只读取键并按服务 ID 去重，结果可能包含尚无有效实例的服务。探测最多读取一个键，空前缀范围也视为可访问。
- 默认组合发现按 `order` 从小到大查询，选用首个非空实例列表。默认先查 etcd，查不到有效实例时再查静态配置。读取超时或失败时，同步方法抛出 `ServiceException`，异步方法返回的 `Future` 以该异常失败，两者都不会切换到静态配置。
- 需要合并多个注册中心或多个 etcd 前缀的实例时，可以将对应的客户端放入 [`AggregatingDiscoveryClient`](../../../infra-service-discovery/README.md)，把静态配置留在组外作为兜底。
- 默认 RPC 客户端首次创建服务连接池时调用 `instances(serviceId)`，之后默认每 10 秒刷新一次。上次查询尚未完成时跳过本次刷新。读取失败或发现客户端取消查询时，保留上一次成功的列表并在下一周期重试；成功读到空列表且没有其他来源时移除旧实例。

## 验证

在仓库根目录运行 `./gradlew :infra-service-discovery-etcd:test --console=plain`。默认跳过需要真实 etcd 的测试。提供一个允许读写的本地测试集群后，以下命令会额外验证实例增删、跨前缀聚合去重、静态地址兜底和通过发现地址完成 TCP 请求响应：

```sh
INFRA_TEST_ETCD_ENDPOINT=http://127.0.0.1:2379 \
  ./gradlew :infra-service-discovery-etcd:test --console=plain
```

集成测试只写入随机的 `/infra/test/<UUID>/` 目录，并在结束时清理测试键。
