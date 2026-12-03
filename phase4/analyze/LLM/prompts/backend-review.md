# 大模型后端代码审查 Prompt

## 模型

- 使用模型：DeepSeek V4.1 Flash 1017（OpenCode `opencode-go/deepseek-v4.1-flash`）
- 审查日期：2026-12-03
- 代码基线：`exp4-analysis-baseline` 对应的 `phase3/code/backend` 源码

## Prompt

```text
你是 Java 17 / Spring Boot 代码审查员。请审查下面的后端代码，重点找出真实、可触发的缺陷，而不是风格建议。

项目背景：
- 活动票务与报名系统，Vue 前端 + Spring Boot 后端 + MySQL + Redis。
- 本地模拟支付和本地验证码日志是已确认的交付设计，不要把它们本身报成漏洞。
- 认证使用 MySQL 会话 Cookie 和 CSRF；没有 JWT。
- 用户角色固定为 PARTICIPANT、ORGANIZER、CHECKER、ADMIN。
- 业务规则以 phase3/docs/api.md、account-auth-update.md、account-recovery-update.md 为准。

审查范围：
1. 认证、会话、CSRF、验证码、限流
2. 注册、找回、换绑、注销
3. 报名、订单、支付、退款、候补
4. 活动、场次、票种、库存、检票
5. 文件上传、海报、导出
6. 定时任务、幂等、并发

输出要求：
- 最多 5 条。
- 每条给出：CWE/缺陷类型、文件、行号、代码片段、触发条件、影响、置信度。
- 区分“确定缺陷”“可能缺陷”“设计取舍/误报”。
- 不要因为缺少跨文件上下文就断言漏洞；如果判断依赖上层校验，请明确说明。
- 不要提出修复代码，只做分析。
```

## 输入材料

- `phase3/code/backend/src/main/java/com/campus/ticketing/service/core/IdentityUseCases.java`
- `phase3/code/backend/src/main/java/com/campus/ticketing/service/core/FileUseCases.java`
- `phase3/code/backend/src/main/java/com/campus/ticketing/service/core/ControlledFiles.java`
- `phase3/code/backend/src/main/java/com/campus/ticketing/service/core/LocalSmsDelivery.java`
- `phase3/code/backend/src/main/java/com/campus/ticketing/service/impl/AuthServiceImpl.java`
- `phase3/code/backend/src/main/java/com/campus/ticketing/dto/requests/Requests.java`
- `phase3/docs/api.md`、`phase3/docs/account-auth-update.md`、`phase3/docs/account-recovery-update.md`

## 说明

这是用于实验记录的提示词与输入范围。模型输出必须由人工对照源码和契约复核，不能直接当作 TP。
