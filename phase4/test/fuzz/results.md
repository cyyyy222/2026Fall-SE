# 模糊测试结果

## 环境

| 项目 | 值 |
| --- | --- |
| 日期 | 2026-12-03 |
| 工具 | Jazzer 0.30.0（`jazzer-junit`） |
| JDK | 17.0.17 |
| 目标 | `DomainRules.csv(String)` |
| 运行模式 | `JAZZER_FUZZ=1` |
| 最大时长 | 30 秒 |
| 初始语料 | 11 条字符串 |

## 运行命令

```powershell
$env:JAVA_HOME='D:\javajdk17'
$env:JAZZER_FUZZ='1'
Set-Location D:\2026Fall-SE\phase3\code\backend
& 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd' -B `
  -Pexp4-fuzz `
  "-Dtest=CsvFuzzTest" test
```

## 实际输出摘要

```text
INFO: Instrumented com.campus.ticketing.exp4.CsvFuzzTest
INFO: Instrumented com.campus.ticketing.service.core.DomainRules
INFO: seed corpus: files: 11 min: 1b max: 17b total: 107b
#18352660 DONE   cov: 9 ft: 9 corp: 3/13b lim: 4096 exec/s: 592021 rss: 1414Mb
Done 18352660 runs in 31 second(s)
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

## 结果

- 执行次数：**18,352,660 次**
- 运行时长：**约 31 秒**
- 发现崩溃：**0 个**
- 断言失败：**0 个**
- 未捕获异常：**0 个**
- JUnit 结果：`Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`
- `crashes/`：空

原始报告：

```text
phase4/test/fuzz/results/com.campus.ticketing.exp4.CsvFuzzTest.txt
phase4/test/fuzz/results/TEST-com.campus.ticketing.exp4.CsvFuzzTest.xml
```

说明：JUnit 的 12 条包含初始种子/回归执行，模糊测试主体是 Jazzer 的约 1835 万次变异执行。

## 结论

- `DomainRules.csv` 在本次 30 秒、约 1835 万次输入下未发现崩溃或断言失败；
- 输出始终满足“整体被双引号包裹”的不变量；
- 未发现新的 CSV 转义缺陷；
- 该结果不能证明方法绝对无缺陷，只说明本次目标、语料和时间范围内未发现问题。

## 限制

- 只 fuzz 了 `DomainRules.csv`，未覆盖数据库、Spring、文件上传等路径；
- Jazzer 统计的 `cov: 9` 是插桩计数器覆盖，不是项目整体行覆盖率；
- 模糊测试不替代单元测试和集成测试；
- 本次没有崩溃用例可复现，`crashes/` 为空是正常结果。
