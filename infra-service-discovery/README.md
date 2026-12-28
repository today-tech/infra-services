# 服务发现

同一个服务有多个发现来源时，先确定哪些来源共同提供实例，哪些只在查不到实例时使用。

| 客户端 | `getInstances(serviceId)` / `instances(serviceId)` 的行为 |
| --- | --- |
| `CompositeDiscoveryClient` | 按顺序查找，返回首个非空列表。默认自动配置采用这个策略。 |
| `AggregatingDiscoveryClient` | 查询所有指定来源，合并结果并按地址去重。需要显式创建。 |

两者都按传入列表的顺序工作，构造时保存列表的不可变副本。`getServices()` 和 `services()` 按顺序收集服务 ID 并去重；`probeNow()` 和 `probe()` 依次探测各来源。任一来源失败都会结束本次操作。

## 聚合两个注册中心，静态地址兜底

下面的 `east` 和 `west` 是两个已有的 `DiscoveryClient`，`simple` 是静态配置客户端：

```java
var registries = new AggregatingDiscoveryClient(List.of(east, west));
var discovery = new CompositeDiscoveryClient(List.of(registries, simple));
Future<List<ServiceInstance>> instances = discovery.instances("orders");
```

`instances()` 会立即发起两次异步查询，等待两边都成功后，按 `east`、`west` 的顺序合并。`getInstances()` 在调用线程依次查询，使用相同的合并规则。

- 同一个服务中，主机名（忽略大小写）和端口相同的记录只保留第一条，包括其 ID、`secure` 和元数据。比较时不解析 DNS。不同地址即使使用相同实例 ID 也会保留。
- 两个来源都成功返回空列表时，才会查询 `simple`。任何一个来源失败，调用方都会收到失败；默认 RPC 客户端遇到 `ServiceException` 时保留上一次成功的地址列表。
- 取消聚合查询或任一异步查询失败、取消时，聚合客户端会尝试取消仍在进行的查询。重复观察同一个 `Future` 不会重新查询。

## 自动配置

当 `east` 和 `west` 已经是容器中的 Bean 时，可用下面的方式声明聚合关系：

```java
@Bean
AggregatingDiscoveryClient registries(@Qualifier("east") DiscoveryClient east,
        @Qualifier("west") DiscoveryClient west) {
  return new AggregatingDiscoveryClient(List.of(east, west));
}
```

自动配置按 `order` 排列顶层客户端，已经放进组合或聚合客户端的 Bean 不会再单独参与顶层查询。上述配置下，默认的 `SimpleDiscoveryClient` 仍在聚合客户端之后提供静态地址。组内顺序由构造参数决定。使用明确的 Bean 名称或具体类型选择成员，避免在定义聚合客户端时注入容器内的全部 `DiscoveryClient`。
