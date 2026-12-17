# 实验四集成测试

## 1. 方案

采用 A 方式：

```text
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-connected")
```

- HTTP 层：MockMvc 模拟请求，完整经过 Filter、Security、CSRF、Interceptor、Controller；
- 业务层：真实 Service、事务；
- 存储层：真实本机 MySQL 8.0.44 + Redis 5.0.14.1；
- 不启动真实 Tomcat 端口，不经过 Vite 代理。

## 2. 测试链路

手册只要求完成 **1 组集成测试**，不要求额外的“分支集成测试”。本组选择正常主链路；异常分支是可选增强，不是硬性要求。

```text
参与者登录
  → 报名
  → 模拟支付
  → 出票
  → 检票员预览
  → 确认检票
  → 重复确认（验证幂等）
```

断言：

- 报名后订单状态 `UNPAID`；
- 支付后订单 `REGISTERED`、票 `VALID`；
- 检票后订单 `CHECKED_IN`、票 `CHECKED`；
- `checkins` 只有 1 条；
- 重复检票返回 `replayed=true`，不新增记录。

### 2.1 模块覆盖（要求至少 5 个）

本组集成测试实际经过以下相关模块：

| 序号 | 模块 | 本测试中的入口/作用 |
| ---: | --- | --- |
| 1 | Web/Controller | `AuthController`、`RegistrationController`、`PaymentController`、`CheckerController` |
| 2 | Security/CSRF | `SecurityConfig`、`SessionAuthenticationFilter`、`CookieCsrfTokenRepository` |
| 3 | 认证与账号 | `AuthServiceImpl`、`IdentityUseCases`、`RateLimitService` |
| 4 | 报名、订单与支付 | `OrderUseCases`、`PaymentSimulator` |
| 5 | 检票 | `CheckInUseCases` |
| 6 | 持久化 | `RecordStore` / `JdbcRecordStore` / `JdbcAccess` |
| 7 | 外部存储 | 真实 MySQL、Redis |

因此满足“一组集成测试包含至少 5 个模块”的要求。

## 3. 测试数据

测试在 `@BeforeAll` 中自行创建，不依赖演示账号或用户数据：

| 数据 | 命名 |
| --- | --- |
| 参与者 | `it_participant_<suffix>` |
| 组织者 | `it_organizer_<suffix>` |
| 检票员 | `it_checker_<suffix>` |
| 类别 | `集成测试类别_<suffix>` |
| 活动 | `集成测试活动_<suffix>` |
| 场次 | `集成测试场次` |
| 票种 | `集成测试票` |

- 手机号使用 `199` 开头的测试号段；
- 密码只用于测试：`ItTest12345`；
- 活动状态 `PUBLISHED`；
- 场次时间设置为当前时间 +1 小时到 +3 小时，保证验票窗口开放；
- 检票员绑定到该场次。

## 4. CSRF 处理

1. `GET /api/auth/csrf` 获取 token 和 `XSRF-TOKEN` Cookie；
2. 登录 POST 带上 Cookie 和 `X-CSRF-TOKEN`；
3. 登录成功后 `XSRF-TOKEN` 被清空，重新获取；
4. 后续报名、支付、检票请求都带 `TICKET_SESSION`、`XSRF-TOKEN` 和 `X-CSRF-TOKEN`。

## 5. 隔离与清理

- 测试方法使用 `@Transactional`，业务数据在测试结束后回滚；
- `@AfterAll` 兜底清理本次 `it_` 夹具；
- 不执行 `TRUNCATE`、`FLUSHDB`、`FLUSHALL`；
- 不修改真实用户、演示账号或已有活动；
- 清理后核验 `it_` 相关表计数为 0。

## 6. 运行

```powershell
$env:JAVA_HOME='D:\javajdk17'
Set-Location D:\2026Fall-SE\phase3\code\backend
& 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd' -B `
  -Pexp4-integration `
  "-Dtest=PurchaseFlowIntegrationTest" test
```

或：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\test\integration\run.ps1
```

前提：

- `application-local-private.yml` 存在；
- MySQL `127.0.0.1:3306` 和 Redis `127.0.0.1:6379` 可用；
- 测试工作目录是 `phase3/code/backend`；
- `app.jobs.enabled=false`，避免后台任务干扰。

## 7. 结果

实际运行结果见 `results.md`。

```text
phase4/test/integration/results/
├─ com.campus.ticketing.exp4.PurchaseFlowIntegrationTest.txt
└─ TEST-com.campus.ticketing.exp4.PurchaseFlowIntegrationTest.xml
```
