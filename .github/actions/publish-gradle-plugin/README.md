# 发布 TODAY INFRA Services Gradle 插件

`Release` 由 `v<版本号>` 标签触发。标签必须匹配根目录 `gradle.properties` 的 `version`，
且 `version` 和 `buildSrc/gradle.properties` 中的 `infraVersion` 都必须使用非快照版本。

1. `publishToMavenCentral` 将所有模块的签名工件打成一个发布包，包含插件实现
   `cn.infra-tech:infra-service-gradle-plugin` 和插件标记 `cn.infra-tech.service:cn.infra-tech.service.gradle.plugin`。
2. 本 Action 通过 `-PportalPublishing=true` 启用 `com.gradle.plugin-publish`，
   调用 `:infra-service-build:infra-service-gradle-plugin:publishPlugins` 发布 `cn.infra-tech.service`。
3. 工作流分别检查 Maven Central 的主 JAR、POM 和 Gradle Plugin Portal 的插件标记 POM。
   两边同步完成后，构建并上传对应版本的 Services 参考手册。

首次发布可能需要在 [Plugin Portal](https://plugins.gradle.org/docs/publish-plugin) 验证域名并等待审核。
如果等待同步超时，请先核实两个平台的发布状态，避免向已发布的版本重复上传。

## GitHub Actions Secrets

| Secret | 用途 |
| --- | --- |
| `SNAPSHOTS_USERNAME`、`SNAPSHOTS_TOKEN` | Central Portal 用户令牌，快照和正式发布共用 |
| `MAVEN_GPG_PRIVATE_KEY`、`SIGNID`、`SIGNPWD` | ASCII-armored 签名私钥、密钥 ID 和密码 |
| `GRADLE_PLUGIN_PUBLISH_KEY`、`GRADLE_PLUGIN_PUBLISH_SECRET` | Plugin Portal API 凭据 |

## 本地验证

在仓库根目录运行以下命令可检查发布任务图，不会上传工件。示例版本仅供验证。

```shell
./gradlew -Pversion=1.0.0-Draft.1 publishToMavenCentral --dry-run
./gradlew -Pversion=1.0.0-Draft.1 -PportalPublishing=true :infra-service-build:infra-service-gradle-plugin:publishPlugins --dry-run
```
