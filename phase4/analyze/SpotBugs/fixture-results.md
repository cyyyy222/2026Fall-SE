# 植入缺陷 SpotBugs 检测结果

扫描对象：`phase4/analysis-fixtures/src/main/java/fixtures/PlantedDefects.java`

扫描命令：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\SpotBugs\run-fixtures.ps1
```

原始报告：

```text
phase4/analyze/SpotBugs/raw-fixtures/spotbugs.html
phase4/analyze/SpotBugs/raw-fixtures/spotbugsXml.xml
```

本次共产生 **15 条**报告，对应 12 个植入缺陷的检出情况如下。

| 编号 | 植入缺陷 | 检出的规则 | 结果 |
| --- | --- | --- | --- |
| P-01 | 空指针解引用 | `NP_ALWAYS_NULL`、`NP_LOAD_OF_KNOWN_NULL_VALUE` | 检出 |
| P-02 | 未初始化字段 | `NP_UNWRITTEN_FIELD`、`UWF_UNWRITTEN_FIELD` | 检出 |
| P-03 | 资源未关闭 | `OS_OPEN_STREAM` | 检出 |
| P-04 | 重复关闭 | 无对应规则 | 未检出 |
| P-05 | 路径穿越 | `PATH_TRAVERSAL_IN`；另有 `DMI_HARDCODED_ABSOLUTE_FILENAME` | 检出 |
| P-06 | SQL 注入 | `SQL_INJECTION_JDBC`、`SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE` | 检出 |
| P-07 | 命令注入 | `COMMAND_INJECTION` | 检出 |
| P-08 | 弱随机数 | `PREDICTABLE_RANDOM`、`DMI_RANDOM_USED_ONLY_ONCE` | 检出 |
| P-09 | 不安全反序列化 | `OBJECT_DESERIALIZATION` | 检出 |
| P-10 | 日志 CRLF 注入 | `CRLF_INJECTION_LOGS` | 检出 |
| P-11 | 硬编码口令 | 无对应规则 | 未检出 |
| P-12 | 先检查后扣减竞态 | 无对应规则 | 未检出 |

## 结论

- SpotBugs + FindSecBugs 对单文件、模式明显的缺陷检出效果较好；
- 重复释放、硬编码口令、业务竞态这类需要语义或跨过程分析的问题，本次没有检出；
- `doubleClose` 和 `raceCondition` 检不出，不代表它们不是缺陷，只说明静态规则的能力边界；
- 正式报告中要把“检出/未检出”与“真实项目扫描”分开描述。
