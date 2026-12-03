# JBMC 形式化验证结果

## 环境

| 项目 | 值 |
| --- | --- |
| JBMC | 6.11.0 (cbmc-6.11.0) |
| 安装方式 | Windows MSI 解压到 `phase4/analyze/JBMC/tools/cbmc/` |
| core-models | `phase4/analyze/JBMC/tools/cbmc/cbmc/lib/core-models.jar` |
| JDK | 17，模型以 `--release 8` 编译 |
| 入口 | `formal.DomainRulesHarness` |
| 命令 | `powershell -ExecutionPolicy Bypass -File .\phase4\analyze\JBMC\run.ps1` |

## 汇总

| 入口 | 结果 | 含义 |
| --- | --- | --- |
| `checkPayDeadline` | PASS | 正常范围内支付截止时间位于 `[accepted, close]` |
| `checkPromotionDeadline` | PASS | 候补确认截止时间位于 `[offered, close]` |
| `checkOverlapsSymmetric` | PASS | 区间重叠关系对称 |
| `checkCheckinClose` | PASS | 正常范围内验票关闭时刻位于 `[start, end]` |
| `checkCheckinWindow` | PASS | 开始前 2 小时开放，关闭边界为半开区间 |
| `checkPayDeadlineOverflow` | FAIL（预期） | 极端 `accepted` 下抛出 `ArithmeticException` |
| `checkPromotionDeadlineOverflow` | FAIL（预期） | 极端 `offered` 下抛出 `ArithmeticException` |
| `checkCheckinOpenOverflow` | FAIL（预期） | 极端 `start` 下抛出 `ArithmeticException` |

原始输出：

```text
phase4/analyze/JBMC/raw/<入口名>.txt
phase4/analyze/JBMC/raw/summary.txt
```

## 反例输入

| 入口 | 反例输入 | 观察 |
| --- | --- | --- |
| `checkPayDeadlineOverflow` | `accepted=9223372036853875808`，`close=9223372036853875809` | `addExact` 溢出，抛出 `ArithmeticException` |
| `checkPromotionDeadlineOverflow` | `offered=9223372036811575808`，`close=9223372036811575809` | `addExact` 溢出，抛出 `ArithmeticException` |
| `checkCheckinOpenOverflow` | `start=-9223372036854775808` | `subtractExact` 溢出，抛出 `ArithmeticException` |

## 结果解释

1. 正常业务范围内的 5 条性质均通过，说明抽取出的时间规则在模型层面保持一致。
2. 3 条 `*Overflow` 入口失败是设计好的：生产代码使用 `Math.addExact`/`Math.subtractExact`，极端 `long` 输入会抛异常。反例输入约为 `9.22e18` 毫秒，远超正常日期范围（当前时间约 `1.7e12` 毫秒），实际业务不可达。因此这里记录为“理论边界/模型反例”，不作为必须修复的业务缺陷。
3. JBMC 6.11 自带 core-models 对 `Math.addExact` 的建模存在异常（曾把 `1 + 900000` 算成 `-4`）。为保证验证结果可信，`FormalDomainRules` 使用语义等价的显式溢出检查 `addExact`/`subtractExact` 替代 `Math.*Exact`。这意味着：
   - 正常范围性质验证的是等价模型；
   - 溢出入口验证的是等价检查，不是 JDK 方法的逐字节实现；
   - 报告中必须写明这一模型替代，不能宣称“已验证 JDK 实现”。
4. JBMC 验证的是 `FormalDomainRules` 抽取模型，不覆盖 Spring、MySQL、Redis、HTTP 和完整业务事务。
