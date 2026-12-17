# 集成测试结果

## 运行环境

| 项目 | 值 |
| --- | --- |
| 日期 | 2026-12-03 |
| JDK | 17.0.17 |
| Spring Boot | 3.5.16 |
| 测试框架 | JUnit 5 + Spring Boot Test + MockMvc |
| MySQL | 本机 `127.0.0.1:3306`，库 `campus_ticketing_dev` |
| Redis | 本机 `127.0.0.1:6379` |
| Profile | `local-connected` |
| 后台任务 | `app.jobs.enabled=false` |

## 执行命令

```powershell
$env:JAVA_HOME='D:\javajdk17'
Set-Location D:\2026Fall-SE\phase3\code\backend
& 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd' -B `
  -Pexp4-integration `
  "-Dtest=PurchaseFlowIntegrationTest" test
```

## 结果

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
Time elapsed: 8.397 s
BUILD SUCCESS
```

原始报告：

```text
phase4/test/integration/results/com.campus.ticketing.exp4.PurchaseFlowIntegrationTest.txt
phase4/test/integration/results/TEST-com.campus.ticketing.exp4.PurchaseFlowIntegrationTest.xml
```

## 模块覆盖

本组集成测试覆盖 6 个代码模块和 2 个外部存储：

1. Web/Controller；
2. Security/CSRF；
3. 认证与账号；
4. 报名、订单与支付；
5. 检票；
6. 持久化/DAO；
7. MySQL；
8. Redis。

满足“一组集成测试至少包含 5 个模块”的新要求。

## 测试步骤与断言

| 步骤 | 操作 | 预期 | 实际 |
| --- | --- | --- | --- |
| 1 | 获取 CSRF，参与者登录 | 200，获得会话 Cookie | 通过 |
| 2 | 创建报名订单 | 201，订单 `UNPAID` | 通过 |
| 3 | 模拟支付 | 201，订单 `REGISTERED`，票 `VALID` | 通过 |
| 4 | 检票员登录并预览 | 200 | 通过 |
| 5 | 确认检票 | 201，订单 `CHECKED_IN`，票 `CHECKED` | 通过 |
| 6 | 重复确认检票 | 200，`replayed=true` | 通过 |
| 7 | 查询 `checkins` | 仅 1 条 | 通过 |

## 数据隔离

- 测试自行创建 `it_participant_<suffix>`、`it_organizer_<suffix>`、`it_checker_<suffix>`；
- 测试活动、场次、票种、类别均使用 `it_`/`集成测试` 前缀；
- 测试方法使用 `@Transactional` 回滚业务数据；
- `@AfterAll` 兜底清理夹具；
- 清理后核验：

```text
users      0
events     0
categories 0
orders     0
tickets    0
checkins   0
```

以上为本次 `it_` 前缀数据计数，不是全表计数。

## 结论

A 方式集成测试通过：

- 真实 Spring 上下文、Security、CSRF、Controller、Service、事务、MySQL 和 Redis 均参与；
- 报名、支付、出票、检票链路状态转换正确；
- 重复检票具备幂等性，不产生第二条签到记录；
- 测试数据可自行创建并清理，不依赖真实用户账号。

## 限制

- MockMvc 不经过真实 Tomcat 端口和 Vite 代理；
- 该测试验证的是本机 MySQL/Redis 环境，不等同于生产部署验证；
- 手册只要求完成 **1 组集成测试**，本次正常主链路已经满足要求；
- 缺 CSRF、未登录、越权、支付过期等异常分支属于可选增强，不是本次实验的硬性要求，尚未纳入本测试类。
