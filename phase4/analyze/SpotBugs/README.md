# SpotBugs 静态分析

本项目后端使用 Java 17 / Spring Boot 3.5，静态分析选择 **SpotBugs + FindSecBugs**。

- SpotBugs：检测空指针、资源未关闭、错误处理、可疑逻辑等问题。
- FindSecBugs：SpotBugs 的安全规则插件，补充 SQL 注入、路径穿越、弱随机数、敏感信息等问题。

## 配置位置

`phase3/code/backend/pom.xml` 中新增了默认不启用的 `analysis` profile：

```xml
<profile>
  <id>analysis</id>
  ...
</profile>
```

正常执行 `mvn test` / `mvn package` 时不会触发 SpotBugs，避免影响日常构建。

## 运行方式

在仓库根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\SpotBugs\run.ps1
```

脚本会：

1. 使用 JDK 17 编译后端主代码；
2. 以 `effort=Max`、`threshold=Low` 运行 SpotBugs；
3. 把 HTML/XML 报告复制到 `phase4/analyze/SpotBugs/raw/`。

也可以手动执行：

```powershell
$env:JAVA_HOME='D:\javajdk17'
Set-Location .\phase3\code\backend
& 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd' -B -Panalysis "-Dmaven.test.skip=true" compile spotbugs:spotbugs
```

报告默认生成在：

```text
phase3/code/backend/target/spotbugs/spotbugs.html
phase3/code/backend/target/spotbugs/spotbugsXml.xml
```

## 查看报告

直接用浏览器打开 `spotbugs.html`，或运行：

```powershell
Start-Process .\phase3\code\backend\target\spotbugs\spotbugs.html
```

XML 用于后续脚本提取，不建议手工阅读。

## 分析后的处理

1. 先看 High / Medium 优先级的问题。
2. 对照源码、调用链和 `phase3/docs/api.md` 判断是否真实可达。
3. 每个工具最多精读 5 条代表性报告，分别记录到：
   - `phase4/analyze/SpotBugs/true_positive.json`
   - `phase4/analyze/SpotBugs/false_positive.json`
4. 每个判定要写出文件、行号、代码片段、触发条件和判定理由。
5. 原始报告保留在 `raw/`，不要只保留人工筛选后的结果。

## 本次结果

真实后端代码扫描摘要见 `real-scan-summary.md`；植入缺陷检测结果见 `fixture-results.md`。

## 植入缺陷扫描

`phase4/analysis-fixtures` 是独立的植入缺陷模块，用于验证工具检出能力：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\SpotBugs\run-fixtures.ps1
```

报告保存到：

```text
phase4/analyze/SpotBugs/raw-fixtures/
```

植入缺陷清单见 `phase4/analysis-fixtures/README.md`。检测结果要与真实项目扫描结果分开记录。

## 说明

- 当前配置的 `failOnError=false` 是为了先收集完整报告；后续接入 CI 时，可以另建 `spotbugs:check` 配合过滤规则，只让高置信度问题阻断构建。
- SpotBugs 对 Spring 依赖注入、record、反射等容易产生误报，必须人工复核，不能把报告数量直接当作缺陷数量。
- 该部分只做静态分析；形式化验证的模型与 harness 在 `phase4/analyze/JBMC/`。
