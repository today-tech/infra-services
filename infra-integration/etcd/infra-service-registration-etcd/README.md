# etcd v3 服务注册

提供端加入 `infra-service-registration-etcd` 并显式启用后，应用在 RPC 服务监听成功后将已导出的服务写入 etcd。调用端可使用 [etcd 服务发现](../infra-service-discovery-etcd/README.md) 读取同一前缀。

## 提供端接入

```groovy
dependencies {
  implementation platform("cn.infra-tech:infra-service-dependencies:$infraServiceVersion")
  implementation "cn.infra-tech:infra-service-starter-provider"
  implementation "cn.infra-tech:infra-service-registration-etcd"
}
```

在 `application.yaml` 中配置：

```yaml
infra:
  service:
    server:
      bind-address: 127.0.0.1
      port: 0
    etcd:
      endpoints:
        - http://127.0.0.1:2379
      prefix: /infra/services/
      timeout: 3s
    registration:
      etcd:
        enabled: true
        lease-ttl: 15s
        metadata:
          zone: east
```

示例用于同机测试。`port: 0` 让系统分配端口，注册时使用实际监听端口。跨主机部署时请将 `server.bind-address` 设置为可接受外部连接的地址；监听通配地址时会通过 `InetService` 选择本机 IP。容器端口映射或多网卡部署可以用 `infra.service.registration.etcd.host` 和 `port` 指定调用方可达的地址。

`LocalServiceHolder` 收集 `@Service` 标记的实现和服务接口，服务 ID 来自服务描述的 `service.id`。默认实例 ID 为 `host:port:serviceId`，也可设置 `infra.service.registration.etcd.instance-id`。同一服务同时运行的实例必须使用不同的 ID，两个 ID 都不能包含 `/`。例如服务 `orders`、实例 `node-1` 会写入 `/infra/services/orders/node-1`。使用以下命令检查本地记录：

```sh
etcdctl get --prefix /infra/services/orders/
```

```json
{"host":"127.0.0.1","port":9010,"secure":false,"metadata":{"version":"v1","zone":"east"}}
```

`metadata` 依次合并服务描述中的属性、服务版本和注册配置，后写入的同名字段优先。请勿将密钥写入服务描述或实例元数据。`secure` 是实例属性，设置它不会为 RPC 启用 TLS。

## 连接与开关

- `infra.service.etcd.*` 提供共享默认值。支持同一集群的多个 HTTP 或 HTTPS 地址，生产环境建议使用 HTTPS 及最小权限账号，通过环境变量提供 `INFRA_SERVICE_ETCD_USERNAME`、`INFRA_SERVICE_ETCD_PASSWORD`。注册端需要实例前缀的读写权限和租约操作权限。
- 注册和发现各自的配置可以覆盖共享默认值。同一进程同时启用时，自动配置要求两者的连接地址、账号、密码、超时一致。自定义 `io.etcd.jetcd.Client` Bean 可以管理私有 CA、客户端证书和连接生命周期。注册模块只释放自己的租约。
- `infra.service.registration.etcd.enabled` 默认关闭。`infra.service.registration.enabled=false` 会关闭注册自动配置。关闭发现不会阻止提供端注册。`infra.service.server.enabled=false` 关闭默认服务端，此时仍可手动使用 `EtcdServiceRegistry`。
- `infra.service.registration.fail-fast` 只控制缺少自动注册实现时的启动检查。已启用的 etcd 注册首次写入失败或实例键冲突时，启动失败，并清理本次已成功注册的实例。

## 租约与下线

每条实例记录绑定独立租约。`lease-ttl` 默认为 `15s`，接受正整数秒，最终有效期由 etcd 决定。jetcd 负责持续续租。租约丢失后，后台线程间隔 1 秒尝试恢复；如果键已由其他实例接管，则停止恢复该实例。服务退出时先停止续租、撤销租约，再关闭监听。异常退出或撤销失败时，etcd 在租约到期后移除关联记录。消费端看到变化的时间还取决于发现刷新周期。

可从 `InstanceRegisteredEvent` 获取注册时的 `EtcdRegistration` 对象，用同一个对象调用 `EtcdServiceRegistry.setStatus`。`OUT_OF_SERVICE` 撤销租约，`UP` 重新登记。`getStatus` 只读取本地注册状态，无法判断远端业务是否健康。

## 验证

在仓库根目录运行 `./gradlew :infra-service-registration-etcd:test --console=plain`。下列命令还会在允许读写和租约操作的本地测试集群中验证动态端口、续租、强制撤销后恢复、实例冲突、注销和发现。测试使用随机的 `/infra/test/<UUID>/` 前缀。

```sh
INFRA_TEST_ETCD_ENDPOINT=http://127.0.0.1:2379 \
  ./gradlew :infra-service-registration-etcd:test :infra-service-discovery-etcd:test --console=plain
```
