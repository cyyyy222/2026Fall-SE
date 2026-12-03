# LLM 原始审查输出

模型：DeepSeek V4.1 Flash 1017
日期：2026-12-03
范围：后端认证、账号、文件、日志、DTO 校验

## 候选 1：自注册账号被错误标记为必须改密

- 类型：业务逻辑 / 状态标记
- 文件：`phase3/code/backend/src/main/java/com/campus/ticketing/service/core/IdentityUseCases.java`
- 行号：179-196，关键在 190
- 代码：

```java
new UserEntity(
    ...,
    true,   // enabled
    true,   // mustChangePassword
    null,
    ...);
```

- 分析：`register` 对自助注册的 PARTICIPANT/ORGANIZER 也写入 `mustChangePassword=true`。之后登录时 `identity()` 会返回 `ForcePasswordUser`，用户必须先改密才能正常使用。管理员/临时密码场景需要强制改密，但自助注册用户是自己设置密码的，AUTH-03 也没有要求注册后强制改密。
- 置信度：高
- 判定：真实缺陷

## 候选 2：替换或删除海报后旧文件未清理

- 类型：资源清理 / 存储泄漏
- 文件：`phase3/code/backend/src/main/java/com/campus/ticketing/service/core/FileUseCases.java`
- 行号：42-57、86-98
- 分析：`replacePoster` 通过 `files.store(...)` 写入新文件并更新 `posterFileId`，但没有对旧 `posterFileId` 调用 `files.delete(...)`；`removePoster` 也只是把字段置空，没有删除物理文件。`ControlledFiles.delete` 已存在但没有被这两个路径使用。持续换海报会留下孤立文件。
- 置信度：中高
- 判定：真实缺陷（严重度低到中）

## 候选 3：本地恢复短信日志直接拼接手机号和临时密码

- 类型：日志注入 / 敏感信息处理
- 文件：`phase3/code/backend/src/main/java/com/campus/ticketing/service/core/LocalSmsDelivery.java`
- 行号：26-36
- 代码：

```java
LOG.info(
    "[LOCAL_RECOVERY_SMS] phone={} account={} initialPassword={} recoveryId={} ...",
    phone,
    username.replace("\r", "\\r").replace("\n", "\\n"),
    password,
    requestId);
```

- 分析：用户名做了 CRLF 转义，但 `phone` 和 `password` 没有。临时密码来自管理员输入，理论上可包含换行，能污染本地日志行；这是本地模拟日志，影响有限，但转义不一致是真实问题。
- 置信度：中
- 判定：真实缺陷（严重度低）

## 候选 4：`imageType` 未判空就访问 `bytes.length`

- 类型：空指针
- 文件：`phase3/code/backend/src/main/java/com/campus/ticketing/service/core/ControlledFiles.java`
- 行号：35
- 分析：`bytes.length` 在参数为 null 时抛 NPE。但 `Requests.PosterUpload` 的 `bytes` 标注 `@NotNull`，Controller 从 `MultipartFile.getBytes()` 取得，HTTP 入口不会传 null。
- 置信度：中
- 判定：误报（上层/API 保证非空）

## 候选 5：`mask` 直接按固定下标截取手机号

- 类型：字符串边界
- 文件：`phase3/code/backend/src/main/java/com/campus/ticketing/service/core/IdentityUseCases.java`
- 行号：478-480
- 分析：`phone.substring(0, 3)`、`phone.substring(7)` 假设手机号至少 7 位。`Requests` 对手机号使用 `[0-9]{11}` 校验，正常入口都是 11 位；数据库演示数据也遵循该规则。
- 置信度：中
- 判定：误报（输入校验保证）

## 结论

5 条候选中：
- 真实缺陷：候选 1、2、3
- 误报：候选 4、5
