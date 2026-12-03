# 实验四单元测试

## 1. 从 phase3 提炼的测试脚本

原始测试已复制到：

```text
phase4/test/unit/extracted/backend/    # 后端 JUnit 测试快照
phase4/test/unit/extracted/frontend/   # 前端 tsx 测试快照
```

包含：

- `DomainRulesTest.java`
- `BusinessUseCasesTest.java`
- `FrameworkContractTest.java`
- `JdbcAndRedisAdapterTest.java`
- `PhoneCodeUseCasesTest.java`
- `SessionAuthenticationFilterTest.java`
- `TestRecordStore.java`
- `auth-errors.test.ts`、`http-csrf.test.ts`、`mock-flows.test.ts`

说明：`extracted/` 是用于报告和追溯的快照，不参与本次 Maven 编译，避免与 `phase3` 原测试产生同名类冲突。

## 2. 本次选择的子功能

选择 **`service/core/DomainRules`** 作为实验报告中的单元测试对象，关注：

- 区间重叠 `overlaps`
- 支付截止 `payDeadline`
- 候补截止 `promotionDeadline`
- 验票窗口 `checkinOpen` / `checkinClose` / `checkinWindow`
- 比例 `ratio`
- CSV 转义 `csv`
- 活动草稿校验 `draft`

新增测试：

```text
phase4/test/unit/java/com/campus/ticketing/exp4/DomainRulesBoundaryTest.java
```

共 **31 条**测试用例，超过手册要求的 10 条。

## 3. 覆盖方法

同时使用：

1. **语句/行覆盖**：覆盖正常路径和异常路径；
2. **判定覆盖**：覆盖时间比较、空值判断、容量判断的真/假分支；
3. **边界值覆盖**：开始/结束相等、开放/关闭边界、容量总和、首场 7 天边界；
4. **等价类划分**：合法草稿、重复 ID、重复名称、缺失字段、非法时间顺序；
5. **异常路径覆盖**：`Math.addExact`/`Math.subtractExact` 溢出。

## 4. 运行方式

测试源码位于 `phase4`，通过后端 `pom.xml` 的 `exp4-unit` profile 加入测试源：

```powershell
$env:JAVA_HOME='D:\javajdk17'
Set-Location D:\2026Fall-SE\phase3\code\backend
& 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd' -B -Pexp4-unit `
  "-Dtest=DomainRulesBoundaryTest" test
```

或直接运行脚本：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\test\unit\run.ps1
```

报告生成在：

```text
phase3/code/backend/target/site/jacoco/index.html
```

本次报告副本：

```text
phase4/test/unit/coverage/
```

## 5. 实际结果

```text
Tests run: 31, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

修复后新增海报清理回归测试：

```text
phase4/test/unit/java/com/campus/ticketing/exp4/FileUseCasesPosterCleanupTest.java
```

执行完整实验测试集：

```text
mvn -B clean test -Pexp4-unit
Tests run: 98, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

其中 66 条为原有后端测试，31 条为 `DomainRules` 边界测试，1 条为海报清理回归测试。

JaCoCo 对 `DomainRules` 的统计：

| 指标 | 覆盖/总数 | 覆盖率 |
| --- | ---: | ---: |
| 指令覆盖 | 354 / 361 | 98.1% |
| 分支覆盖 | 76 / 92 | 82.6% |
| 行覆盖 | 59 / 59 | 100.0% |
| 方法覆盖 | 9 / 9 | 100.0% |

满足手册要求：

- 测试用例 31 条，超过 10 条；
- 行覆盖率达到 100%，超过 80%。

## 6. 边界用例摘录

- 区间端点相接时不重叠；
- 支付/候补截止时间等于或早于关闭时间；
- 验票开始前 2 小时、关闭时刻的半开区间；
- 活动时长为 0 或负数；
- 比例分母为 0、舍入、负数；
- CSV 空字符串、逗号、双引号、换行、公式前缀；
- 草稿重复场次 ID/名称、重复票种 ID/名称；
- 容量总和超过场次容量；
- 首场正好 7 天和超过 7 天；
- 报名截止晚于开始、放票时间已过；
- 超过 20 个场次；
- 极端 `long` 输入触发 `ArithmeticException`。

## 7. 备注

- 修复阶段新增了海报清理回归测试；`DomainRules` 测试仍为 31 条；
- `exp4-unit` 和 `coverage` 相关插件只在显式 profile 下启用，不影响默认构建；
- `extracted/` 中的测试快照不参与编译，避免重复类。
