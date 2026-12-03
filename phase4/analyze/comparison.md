# 三种分析工具 TP/FP 对比

## 1. 样本与统计口径

- 基线：`exp4-analysis-baseline` 对应的后端源码
- 每个工具最多精读 5 条报告，尽量覆盖不同类型
- 误报率按本次抽样计算：`FP / (TP + FP)`
- 该结果只代表本次抽样，不代表全部 313 条 SpotBugs 报告或全部业务分支

## 2. 各工具结果

| 工具 | 精读数量 | TP | FP | 本次误报率 | 主要发现 |
| --- | ---: | ---: | ---: | ---: | --- |
| SpotBugs + FindSecBugs | 5 | 2 | 3 | 60% | 死代码、未使用依赖；空指针和日志注入多为误报 |
| 大模型（DeepSeek V4.1 Flash 1017） | 5 | 1 | 4 | 80% | 海报文件未清理；自注册改密/日志/空指针/字符串越界为误报 |
| JBMC 6.11.0 | 5 | 3 | 2 | 40% | 3 个极端 long 溢出反例；2 个首次运行的工具/模型假反例 |

### SpotBugs 明细

- TP：`GovernanceUseCases` 未使用私有方法、`ReportingUseCases` 未读取字段。
- FP：`ControlledFiles.store` 空指针（受控 key 保证父目录非空）、`SystemStatusServiceImpl.health` 空指针（Spring 保证工厂非空）、`PhoneCodeUseCases.issue` 日志注入（手机号/验证码受控）。

### 大模型明细

- TP：替换/删除海报后旧文件未清理。
- FP：自注册强制改密（模型误读 `UserEntity` 构造器参数顺序）、本地恢复日志未转义（手机号/临时密码受 `1[0-9]{10}` 和 `[A-Za-z0-9]{8,72}` 约束）、`ControlledFiles.imageType` 空指针（API `@NotNull` 保证）、`IdentityUseCases.mask` 字符串越界（手机号 `[0-9]{11}` 保证）。

### JBMC 明细

- TP：`payDeadline`、`promotionDeadline` 的 `addExact` 溢出，`checkinOpen` 的 `subtractExact` 下溢；输入约为 `9.22e18` 毫秒，正常日期范围不可达，严重度按理论边界处理。
- FP：首次运行缺少 `core-models.jar` 导致 `Math.addExact`/`Math.subtractExact` 被 stub；修正工具路径和 harness 前置条件后相关入口 PASS。

## 3. 植入缺陷检出

SpotBugs 对 12 个植入缺陷检出 9 个：

- 检出：空指针、未初始化字段、资源未关闭、路径穿越、SQL 注入、命令注入、弱随机数、不安全反序列化、日志 CRLF 注入。
- 未检出：重复关闭、硬编码口令、先检查后扣减竞态。

说明静态规则擅长单文件、模式明显的问题，对语义型重复释放、凭据硬编码和并发竞态能力有限。

## 4. 能力对比

| 缺陷类型 | SpotBugs | 大模型 | JBMC |
| --- | --- | --- | --- |
| 空指针/未初始化 | 强 | 中 | 强（模型内） |
| 资源未关闭 | 强 | 中 | 弱 |
| SQL/命令/路径注入 | 强（FindSecBugs） | 强 | 弱 |
| 日志注入 | 中 | 中 | 弱 |
| 业务状态错误 | 弱 | 强 | 中 |
| 并发/竞态 | 弱 | 中 | 中（建模困难） |
| 金额/时间边界 | 中 | 中 | 强 |
| 死代码/未使用字段 | 强 | 中 | 弱 |
| 跨文件调用链/框架语义 | 弱 | 强 | 弱 |

## 5. 误报原因

### SpotBugs

- 缺少跨文件/框架语义：看不到 Spring 容器保证、Controller 的 `@NotNull` 和输入正则；
- record/DTO 的可变引用告警在 `EI_EXPOSE_REP*` 中大量出现；
- 设计取舍被当成缺陷，例如本地模拟支付、日志输出验证码；
- 路径/字符串约束无法从正则和调用链推导。

### 大模型

- 只看到局部文件时，容易忽略 Controller 校验和上层保证；
- 对“可能”问题倾向保守报告；
- 业务规则需要同时读 `api.md` 和账号规则，否则会把管理员/临时密码场景与自注册场景混淆；
- 构造器参数顺序可能被误读，例如把 `enabled=true` 当成 `mustChangePassword=true`；
- 输出不完全稳定，需要人工复核。

### JBMC

- 模型抽取不完整：Spring、MySQL、Redis、HTTP 不在模型内；
- 缺少 `core-models.jar` 时标准库方法被 stub，产生假反例；
- harness 前置条件写错会把正常输入误判为反例；
- `--unwind` 有界，超出边界的路径不保证覆盖；
- 反例可能理论可达但业务不可达，需要单独判断严重度。

## 6. 推荐组合

1. **CI 静态门禁**：SpotBugs + FindSecBugs 扫描主代码，先只阻断高置信度规则；配合 ESLint/TypeScript 检查前端。
2. **业务审查**：大模型按模块审查认证、订单、退款、库存、文件，输出必须人工对照契约和调用链。
3. **核心规则**：JBMC 只验证抽取出的纯函数/时间金额规则，不作为完整系统证明。
4. **植入缺陷回归**：保留 `analysis-fixtures`，每次调整规则后重新跑，观察检出率变化。

结论：三类工具互补，不能互相替代。SpotBugs 适合快速、可重复的代码模式检查；大模型适合业务逻辑线索；JBMC 适合少量核心规则的严格验证。
