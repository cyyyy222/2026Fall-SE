# JBMC 反例摘要

完整 trace 由 `run.ps1` 重新生成，体积较大，不提交到仓库。下面保留报告需要的反例输入和结果。

| 入口 | 结果 | 反例输入 | 观察 |
| --- | --- | --- | --- |
| `checkPayDeadline` | PASS | - | 正常范围内截止时间位于 `[accepted, close]` |
| `checkPromotionDeadline` | PASS | - | 正常范围内截止时间位于 `[offered, close]` |
| `checkOverlapsSymmetric` | PASS | - | 区间重叠对称 |
| `checkCheckinClose` | PASS | - | 正常范围内关闭时刻位于 `[start, end]` |
| `checkCheckinWindow` | PASS | - | 开始前 2 小时开放，关闭边界为半开区间 |
| `checkPayDeadlineOverflow` | FAIL（预期） | `accepted=9223372036853875808`，`close=9223372036853875809` | `addExact` 溢出，抛 `ArithmeticException` |
| `checkPromotionDeadlineOverflow` | FAIL（预期） | `offered=9223372036811575808`，`close=9223372036811575809` | `addExact` 溢出，抛 `ArithmeticException` |
| `checkCheckinOpenOverflow` | FAIL（预期） | `start=-9223372036854775808` | `subtractExact` 下溢，抛 `ArithmeticException` |

这些反例输入约为 `9.22e18` 毫秒，远超出正常日期范围（当前时间约 `1.7e12` 毫秒），报告按“理论边界”处理。

## 工具限制

1. JBMC 6.11 的 core-models 对 `Math.addExact` 建模异常，模型使用等价的显式溢出检查。
2. 缺少 `core-models.jar` 时标准库方法会被 stub，产生假反例。
3. 正式结果以 `phase4/analyze/JBMC/raw/summary.txt` 和 `results.md` 为准。
