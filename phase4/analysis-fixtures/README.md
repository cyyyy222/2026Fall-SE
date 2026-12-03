# 实验四主动植入缺陷模块

本模块用于验证 SpotBugs + FindSecBugs 对已知缺陷的检出能力。它独立于 `phase3/code/backend`，不会被 Spring 扫描，也不会进入后端 JAR。

## 文件

```text
src/main/java/fixtures/PlantedDefects.java
```

## 缺陷清单与预期

| 编号 | 方法 | 缺陷类型 | 预期检测规则 |
| --- | --- | --- | --- |
| P-01 | `nullDereference` | 空指针解引用 | SpotBugs `NP_ALWAYS_NULL` |
| P-02 | `uninitializedFieldDereference` | 未初始化字段 | SpotBugs `NP_UNWRITTEN_FIELD` / `NP_NULL_ON_SOME_PATH` |
| P-03 | `resourceLeak` | 资源未关闭 | SpotBugs `OS_OPEN_STREAM` |
| P-04 | `doubleClose` | 重复关闭/重复释放 | 预期难以静态识别，用于对比 |
| P-05 | `pathTraversal` | 路径穿越 | FindSecBugs 路径穿越规则 |
| P-06 | `sqlInjection` | SQL 注入 | FindSecBugs `SQL_INJECTION_JDBC` |
| P-07 | `commandInjection` | 命令注入 | FindSecBugs `COMMAND_INJECTION` |
| P-08 | `weakRandomToken` | 弱随机数 | FindSecBugs `PREDICTABLE_RANDOM` |
| P-09 | `insecureDeserialization` | 不安全反序列化 | FindSecBugs `OBJECT_DESERIALIZATION` |
| P-10 | `logInjection` | 日志 CRLF 注入 | FindSecBugs `CRLF_INJECTION_LOGS` |
| P-11 | `hardcodedPassword` | 硬编码口令 | FindSecBugs `HARD_CODE_PASSWORD` |
| P-12 | `raceCondition` | 先检查后扣减竞态 | 静态工具通常难以识别，用于对比 |

“预期规则”只是设计目标，最终以实际扫描结果为准；未检出的项目也要记录，不能只保留成功的部分。

## 运行

```powershell
$env:JAVA_HOME='D:\javajdk17'
Set-Location D:\2026Fall-SE\phase4\analysis-fixtures
& 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd' -B -Panalysis "-Dmaven.test.skip=true" compile spotbugs:spotbugs
```

报告生成在：

```text
target/spotbugs/spotbugs.html
target/spotbugs/spotbugsXml.xml
```

也可以使用 `phase4/analyze/SpotBugs/run-fixtures.ps1`，脚本会把报告复制到 `phase4/analyze/SpotBugs/raw-fixtures/`。

实际检测结果见 `phase4/analyze/SpotBugs/fixture-results.md`。

## 注意

- 这些缺陷是**故意植入**的，不能复制到生产代码。
- 不要为了让工具报告而修改真实业务代码。
- 报告中要区分“真实项目代码扫描结果”和“植入缺陷扫描结果”。
