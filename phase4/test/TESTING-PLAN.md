# 实验四软件测试规划

> 当前进度：单元测试已实现并运行，31 条全部通过，`DomainRules` 行覆盖率 100%；A 方式集成测试已实现并运行，报名-支付-出票-检票链路通过；Jazzer 对 `DomainRules.csv` 的模糊测试已运行，约 1835 万次未发现崩溃；已修复 3 个缺陷，修复后完整测试集 98 条通过；`.github/workflows/ci.yml` 已创建并完成本地命令验证，待推送后截图。详情见 `phase4/test/unit/README.md`、`phase4/test/integration/results.md`、`phase4/test/fuzz/results.md`、`phase4/test/ci/README.md`。

## 1. 目标与边界

本阶段只规划测试，不进行缺陷修复。测试对象是当前 `phase3/code` 的应用代码和分析工具配置，目标是：

1. 用单元测试覆盖一个子功能，达到 80% 覆盖率或 10 条以上用例；
2. 完成 1 组集成测试；
3. 完成模糊测试并记录能造成崩溃的输入；
4. 配置 GitHub Actions CI，并保留成功运行截图；
5. 为最后一阶段的缺陷修复提供回归用例。

## 2. 测试环境

| 项目 | 环境 |
| --- | --- |
| 操作系统 | Windows 本地 + Ubuntu GitHub Actions |
| JDK | 17 |
| Maven | 3.9.4 |
| 后端 | Spring Boot 3.5.16 |
| 前端 | Vue 3 + TypeScript + Vite，Node >= 22.12 |
| 数据库 | 本机 MySQL 8.0.44，库 `campus_ticketing_dev` |
| 缓存 | 本机 Redis 5.0.14.1 |
| 单元测试 | JUnit 5 + AssertJ + Mockito |
| 覆盖率 | JaCoCo |
| 模糊测试 | Jazzer（Java）；如果不可用，按手册允许的方式另选项目/工具 |

## 3. 单元测试与覆盖率

### 3.1 选择子功能

优先选择纯规则模块 `service/core/DomainRules` 作为覆盖率目标：

- 区间重叠 `overlaps`
- 支付截止 `payDeadline`
- 候补截止 `promotionDeadline`
- 验票窗口 `checkinOpen` / `checkinClose` / `checkinWindow`
- 比例 `ratio`
- CSV 转义 `csv`
- 草稿校验 `draft`

现有 `DomainRulesTest` 已有基础用例，但需要补充边界、异常和等价类，确保达到至少 10 条测试或 80% 行/分支覆盖率。

### 3.2 建议用例

| 类别 | 用例 |
| --- | --- |
| 区间重叠 | 完全分离、部分重叠、包含、端点相接、零长度区间 |
| 支付/候补截止 | 正常截断、等于活动关闭时间、关闭时间更早、边界值 |
| 验票窗口 | 开始前 2 小时之前、正好开放、活动中点之前、正好关闭、关闭之后 |
| 比例 | 分母为 0、正数、小数舍入、负数/极大值 |
| CSV | 普通文本、逗号、双引号、换行、公式前缀 `=+-@` |
| 草稿 | 重复场次 ID、重复票种 ID、开始晚于结束、报名截止晚于开始、容量总和超限、首场超过 7 天 |

### 3.3 覆盖率工具

在后端 `pom.xml` 增加默认不启用的 `coverage` profile，使用 JaCoCo：

```xml
<profile>
  <id>coverage</id>
  <build>
    <plugins>
      <plugin>
        <groupId>org.jacoco</groupId>
        <artifactId>jacoco-maven-plugin</artifactId>
        <version>0.8.x</version>
        <executions>
          <execution>
            <goals><goal>prepare-agent</goal></goals>
          </execution>
          <execution>
            <id>report</id>
            <phase>test</phase>
            <goals><goal>report</goal></goals>
          </execution>
        </executions>
      </plugin>
    </plugins>
  </build>
</profile>
```

命令：

```powershell
$env:JAVA_HOME='D:\javajdk17'
Set-Location D:\2026Fall-SE\phase3\code\backend
& 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd' -B -Pcoverage test jacoco:report
```

报告：

```text
phase3/code/backend/target/site/jacoco/index.html
```

验收：`DomainRules` 行覆盖率 >= 80%，或该子功能测试用例 >= 10 条。

## 4. 集成测试

### 4.1 目标

手册只要求完成 **1 组集成测试**，不要求分支集成测试或异常分支全覆盖。本组选择正常主链路；异常分支作为可选增强。

验证一个真实业务流程：

```text
参与者登录 → 报名 → 未支付订单 → 模拟支付 → 出票 → 检票员预览/确认检票
```

同时验证 MySQL 与 Redis 的真实交互：

- MySQL：账号、会话、订单、票、支付、检票记录；
- Redis：验证码、限流或任务锁；
- HTTP：Cookie 会话、CSRF、错误响应。

### 4.2 方式

优先使用 Spring Boot 测试 + 真实本机 MySQL/Redis，测试数据单独创建：

- 不重置数据库；
- 不导入演示数据覆盖现有数据；
- 使用本次新建的测试账号和活动；
- 测试结束后只清理本测试创建的数据，或保留并明确标记。

如果 Spring 测试环境准备成本过高，则使用现有 `requests/*.py` 中的接口脚本做一组真实 HTTP 集成测试，但必须先阅读脚本范围，避免撤销用户会话或修改演示数据。

### 4.3 记录

集成测试报告记录：

- 测试目的和对象；
- 环境、工具、启动方式；
- 前置数据和隔离方式；
- 预期输出与实际输出；
- 失败时的 traceId、HTTP 状态和错误 code。

## 5. 模糊测试

### 5.1 工具选择

项目是 Java/Spring，不适合直接使用 AFL++。按手册允许的替代方式，选择 Jazzer 对 Java 方法做覆盖率引导模糊测试。

候选目标：

1. `ControlledFiles.imageType(byte[])`：图片字节解析、格式判断、像素上限；
2. `DomainRules.csv(String)`：引号、换行、公式前缀；
3. 请求 DTO 的 JSON 反序列化/校验边界。

优先选择 `imageType`，因为它直接处理不可信文件字节，容易出现异常、资源消耗和解析边界问题。

### 5.2 记录

- 模糊测试工具和版本；
- 目标方法和初始语料；
- 运行时长、执行次数、覆盖率摘要；
- 能造成崩溃/异常的测试用例，保存到：

```text
phase4/test/fuzz/crashes/
```

如果 Jazzer 无法安装，按手册允许的方式另选项目或工具，并在报告中说明原因，不能伪造崩溃用例。

## 6. 持续集成（CI）

### 6.1 触发条件

```yaml
on:
  push:
    branches: [ main ]
  pull_request:
    branches: [ main ]
```

### 6.2 主要步骤

1. `actions/checkout@v4`
2. `actions/setup-java@v4`，Temurin 17
3. Maven 缓存
4. 后端单元测试：`mvn -B test`
5. 前端 Node 22：`npm ci`、`npm test`、`npm run build`
6. 可选：JaCoCo 报告、SpotBugs `analysis` profile
7. 上传测试/覆盖率报告 artifact

如果集成测试需要 MySQL/Redis，在 workflow 中增加 service 容器；如果时间不足，CI 只跑单元测试和前端检查，集成测试保留为本地报告。

### 6.3 交付

- `.github/workflows/ci.yml` 完整内容；
- 对触发条件、JDK/Node 版本、缓存、测试步骤的注释；
- GitHub Actions 成功运行截图，显示 workflow 名称、触发事件和绿色步骤。

## 7. 测试数据与安全

- 不使用真实用户数据；
- 不运行会清库、重置口令或撤销他人会话的脚本；
- 测试账号标明用途，避免与用户当前登录的单会话账号冲突；
- 不在日志、截图或报告中暴露验证码、密码、Cookie、token、哈希；
- 本机 MySQL/Redis 连接信息继续放在被忽略的私有配置中。

## 8. 建议时间安排

| 时间 | 工作 |
| --- | --- |
| 12 月 4–6 日 | 补 `DomainRules` 单元测试、接入 JaCoCo、记录覆盖率 |
| 12 月 6–9 日 | 设计并执行 1 组集成测试，记录预期/实际输出 |
| 12 月 9–12 日 | 配置 Jazzer，运行模糊测试，保存崩溃输入 |
| 12 月 12–15 日 | 编写 GitHub Actions workflow，推送并截图；处理 CI 问题 |
| 12 月 15–17 日 | 汇总测试报告，留出最终修复和打包时间 |

## 9. 风险

| 风险 | 应对 |
| --- | --- |
| Jazzer 安装/运行失败 | 按手册允许的替代方案选择其他工具/项目，保留失败证据 |
| 本机 MySQL/Redis 被其他任务占用 | 使用独立测试账号和数据，不与用户共用会话 |
| CI 中集成测试依赖数据库 | CI 先跑单元测试；集成测试放本地或 service 容器 |
| 覆盖率报告包含测试夹具 | 排除 `analysis-fixtures`、DTO、生成代码，报告中说明统计范围 |
| 测试发现缺陷 | 本阶段只记录，不修复；留到最后一阶段 |

## 10. 验收清单

- [ ] 后端单元测试通过
- [ ] 前端测试和 build 通过
- [ ] `DomainRules` 覆盖率达到 80% 或用例 >= 10
- [ ] 完成 1 组真实集成测试并记录预期/实际输出
- [ ] 完成模糊测试并保存崩溃用例
- [ ] `ci.yml` 提交并运行成功
- [ ] GitHub Actions 成功截图
- [ ] 测试报告包含环境、工具、方法、结果和限制
- [ ] 未进行缺陷修复
