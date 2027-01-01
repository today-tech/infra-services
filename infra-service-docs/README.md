# TODAY INFRA Services 参考手册

[概述](modules/ROOT/pages/index.adoc) · [快速入门](modules/ROOT/pages/getting-started.adoc) · [应用接入](modules/ROOT/pages/application.adoc)

本模块使用 Antora 和 AsciiDoc 构建中文参考手册。使用 Git 检出仓库，准备 JDK 25，在仓库根目录运行：

```shell
./gradlew :infra-service-docs:antora
```

打开 `infra-service-docs/build/site/index.html` 即可阅读。首次构建由 Gradle 安装 Node.js 和 npm 依赖，并从 GitHub 下载 [TODAY Antora UI](https://github.com/today-tech/antora-ui)。依赖和主题已缓存时可加 `--offline`。也可以在 `antora` 任务后加 `--ui-bundle-url=/absolute/path/to/ui-bundle.zip` 使用本地主题。

| 任务 | 用途 |
| --- | --- |
| `:infra-service-docs:generateAntoraResources` | 把版本信息和示例源码写入 `build/generated-antora-resources/` |
| `:infra-service-docs:antora` | 生成资源，检查引用并构建静态站点。Antora 报告警告或错误时构建失败 |
| `:infra-service-docs:docsZip` | 构建整站并打包为 `build/distributions/infra-services-<版本>-docs.zip`，解压后从 `index.html` 访问 |

文档不参与 Services BOM 和 Maven 发布。站点读取当前 Git 工作树，修改 `.adoc` 后可以直接重新构建。

## 增加页面

1. 在 `modules/ROOT/pages/` 下添加 `.adoc`，用 `= 标题` 开头。
2. 在 [nav-root.adoc](modules/ROOT/nav-root.adoc) 加入 `* xref:rpc/client.adoc[]` 这样的条目。引用页面时使用相对于 `pages/` 的路径，空方括号会显示目标标题。
3. 使用 `{infra-service-version}` 和 `{infra-version}` 引用 Services 与框架版本。在代码块中展开版本时使用 `[source,groovy,subs="verbatim,attributes"]`。
4. 运行 `./gradlew :infra-service-docs:antora`，检查正文、导航和上下页链接。

[antora.yml](antora.yml) 定义组件、导航和公共属性，[antora-playbook.yml](antora-playbook.yml) 定义内容来源、扩展与主题。Gradle 在运行 Antora 前生成资源，由 Collector 读取。请修改源文件，`build/` 下的内容会被覆盖。

## 引用测试里的 Java 代码

在测试源码中用 `// tag::名称[]` 和 `// end::名称[]` 标出片段，在页面中引用：

```asciidoc
[source,java]
----
include::example$ClientInvocationExampleTests.java[tag=observe-twice,indent=0]
----
```

新增示例文件时，在 [build.gradle](build.gradle) 的 `generateAntoraResources` 中声明来源。站点构建只提取片段，验证示例行为请运行对应测试：

```shell
./gradlew :infra-service-provider:test --tests infra.service.examples.ClientInvocationExampleTests --console=plain
```

## 配置示例

用一个 YAML 块生成 YAML 和 Properties 两个选项卡：

```asciidoc
[configprops,yaml]
----
infra:
  service:
    client:
      request-timeout: 3s
----
```

Properties 选项卡将映射展开为点分键，列表使用 `[0]` 等索引，多文档以 `#---` 分隔。请使用映射作为根节点。转换后的 Properties 不保留 YAML 注释。

构建站点后，可以在本目录运行 `npm test` 验证转换和选项卡渲染。扩展和测试来自 [TODAY Infrastructure 文档模块](https://github.com/today-tech/today-infrastructure/tree/master/infra-docs/extensions)，采用 [Apache License 2.0](../LICENSE)。
