# 后端真实代码 SpotBugs 扫描摘要

- 基线：`exp4-analysis-baseline` 对应的后端源码
- 工具：SpotBugs 4.10.5.0 + FindSecBugs 1.14.0
- 命令：`mvn -Panalysis -Dmaven.test.skip=true compile spotbugs:spotbugs`
- 范围：`com.campus.ticketing.-`，不含测试代码
- 原始报告：`raw/spotbugs.html`、`raw/spotbugsXml.xml`

## 总数

| 优先级 | 数量 |
| --- | ---: |
| Priority 1（高） | 0 |
| Priority 2（中） | 171 |
| Priority 3（低） | 142 |
| 合计 | 313 |

修复 3 个缺陷后复扫为 **310 条**：`UPM_UNCALLED_PRIVATE_METHOD` 从 1 降到 0，`URF_UNREAD_FIELD` 从 25 降到 24。

## 按规则统计

| 规则 | 数量 | 备注 |
| --- | ---: | --- |
| `EI_EXPOSE_REP2` | 123 | 构造器保存外部可变引用，DTO/record 居多 |
| `SPRING_ENDPOINT` | 100 | FindSecBugs 信息性标记，不是缺陷 |
| `EI_EXPOSE_REP` | 40 | getter 返回可变引用 |
| `URF_UNREAD_FIELD` | 25 | 未读取字段/依赖 |
| `REC_CATCH_EXCEPTION` | 4 | 捕获 `Exception` 的可疑写法 |
| `CRLF_INJECTION_LOGS` | 3 | 日志 CRLF 注入 |
| `NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE` | 3 | 可能空指针 |
| 其他 | 15 | `DM_EXIT`、`COOKIE_USAGE`、`CT_CONSTRUCTOR_THROW` 等 |

## 初筛候选

以下只是待人工判定的候选，不是最终 TP/FP 结论。

| 候选 | 位置 | 初筛 |
| --- | --- | --- |
| `NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE` | `ControlledFiles.store` 第 70～71 行 | 倾向 FP，受控 key 保证父目录非空 |
| `NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE` | `SystemStatusServiceImpl.health` 第 34 行 | 倾向 FP，Spring 已初始化连接工厂 |
| `UPM_UNCALLED_PRIVATE_METHOD` | `GovernanceUseCases.restrict` 第 516 行 | TP，已删除死代码 |
| `URF_UNREAD_FIELD` | `ReportingUseCases.workflows` 第 22/29 行 | TP，已删除未使用依赖 |
| `CRLF_INJECTION_LOGS` | `PhoneCodeUseCases.issue` 第 109 行 | 需确认手机号是否已严格校验 |
| `CRLF_INJECTION_LOGS` | `LocalSmsDelivery.recovery` 第 30 行 | 需确认手机号/临时密码是否受控 |

## 注意

- `SPRING_ENDPOINT` 不是缺陷，统计误报率时应排除。
- `EI_EXPOSE_REP*` 大量出现在 DTO/record 中，不能直接算作真实缺陷。
- 真实项目扫描结果与 `analysis-fixtures` 的植入缺陷结果要分开统计。
