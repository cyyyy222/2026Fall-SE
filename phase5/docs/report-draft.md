# 实验五 API 设计与 Docker 容器化 实验报告（草稿）

> 学号：________  
> 姓名：________  
> 日期：________  
>
> 说明：本文件是报告草稿，标有“待补充/待截图”的位置需要在完成本地截图或线上平台提交后替换为实际内容。

## 一、项目概况

- **项目题目**：活动票务与报名系统（实验五公共契约中的 `events` 项目）
- **开发语言**：Java 17 语法、Java 21 运行（纯 JDK 标准库，无第三方依赖）
- **数据存储**：本地数据文件 `/data/state.json`（JSON 快照，临时文件 + fsync + 原子替换），容器重建并复用 `/data` 卷后保留账号、初始化状态、会话和业务记录
- **前序实验基础**：
  - phase3 已实现 Vue 3 桌面前端 + Java Spring Boot 三层后端 + MySQL + Redis 的活动票务与报名系统；
  - 本次实验五不修改 phase3 项目，而是按课程公共 API 契约单独抽离出账号与业务记录的公共操作，形成 `phase5/code/` 下的独立 Java 小服务，并补充容器化配置。

本实验实现的项目身份为 `events`，角色包括：

- `participant`：普通注册默认角色（参与者）
- `admin`：业务管理员
- `organizer`、`checker`：本项目可选角色，当前实现中可被管理员授予，对业务记录拥有只读权限

## 二、API 设计与实现

### 2.1 总体接口

服务监听 `0.0.0.0:8080`，使用课程公共契约 `common-v1`。

账号相关操作：

- `GET /v1/ready`：就绪检查，返回 `ready`、`contract`、`project`、`initialized`
- `POST /v1/bootstrap`：使用环境变量 `COURSE_BOOTSTRAP_TOKEN` 初始化唯一初始业务管理员
- `POST /v1/accounts`：注册普通账号（默认角色 `participant`）
- `GET /v1/accounts`：管理员查看全部账号（含停用账号，按 ID ASCII 升序）
- `POST /v1/auth/login`：账号密码登录，签发独立 Bearer 令牌
- `POST /v1/auth/logout`：登出并撤销当前令牌
- `GET /v1/me`：查询当前令牌对应的账号
- `PUT /v1/accounts/{accountId}/access`：管理员更新目标账号的角色和启停状态

业务记录操作：

- `POST /v1/item`：管理员新增记录
- `GET /v1/item`：查询列表（省略 `id`）或单条详情（提供 `id`）
- `PATCH /v1/item?id=...`：管理员修改金额 `value`
- `DELETE /v1/item?id=...`：管理员删除记录

实现分层：

- `Main`：读取环境变量，初始化存储，启动 JDK 内置 `HttpServer`
- `ApiServer`：路由、请求解析、字段校验、鉴权/角色检查、响应映射
- `Store`：状态模型与 `/data/state.json` 持久化，写操作在锁内复制状态并原子提交
- `Json`：严格 JSON 解析与序列化（拒绝重复字段、非法常量、未转义控制字符）
- `Passwords`：加盐 PBKDF2-HMAC-SHA256 密码哈希
- `ApiException`：统一错误状态码、错误码与响应头

### 2.2 以 `POST /v1/item` 为例说明

- **路径与方法**：`POST /v1/item`
- **权限**：需要有效 Bearer 登录令牌，且当前账号角色必须是 `admin`；`participant` 写入返回 `403 FORBIDDEN`
- **请求头**：`Content-Type: application/json`，UTF-8 编码
- **请求字段**：
  - `value`：必填，整数金额（单位：分），范围 `0` 到 `1000000`（含两端）
  - 对应业务字段：活动票务中的**票种价格（分）**
  - 其他参数：服务端生成记录 `id`；本实验最小实现只保存课程要求的记录金额，后续可按原项目业务规则补齐默认活动、场次、票种名称和名额等关联数据
- **成功响应**：`201 Created`，返回 `{"id":"I1"}` 一类的记录标识
- **失败示例**：
  - 缺少 `value`（如 `{}`）返回 `422 INVALID_REQUEST`
  - `value` 不是整数（如 `9.9`）或越界（如 `1000001`、负数）返回 `422 INVALID_REQUEST`
  - 普通账号调用返回 `403 FORBIDDEN`
  - 未登录返回 `401 UNAUTHENTICATED`
  - 损坏 JSON 或重复键返回 `400 INVALID_JSON`
  - 非 JSON 媒体类型返回 `415 UNSUPPORTED_MEDIA_TYPE`

HTTP 入口复用已有业务校验思路：先完成认证和权限判断，再校验查询参数、媒体类型、JSON 结构和字段取值，最后统一写入存储并返回结构化结果。校验失败不会修改已有记录。

### 2.3 另选业务动作设计：活动报名

> 本实验公共接口只强制要求 `/v1/item` 的业务记录操作；按实验手册要求，以下为结合活动票务项目额外设计的业务动作（只做设计说明）。

- **业务动作**：参与者报名活动场次并占用名额（本人报名）
- **方法与路径**：`POST /v1/enrollments`
- **权限**：需要有效 Bearer 令牌，角色为 `participant`
- **请求字段**：
  - `sessionId`：场次 ID，必填字符串
  - `ticketTypeId`：票种 ID，必填字符串
  - `quantity`：报名张数，整数，当前限制为 1
- **成功响应**：`201 Created`
  ```json
  {
    "enrollmentId": "E1001",
    "orderId": "O1001",
    "status": "pending_payment",
    "amount": 990,
    "expiresAt": "2026-12-20T12:00:00+08:00"
  }
  ```
  语义：先创建未支付订单并占用名额，用户随后确认模拟支付，支付成功后生成电子票；0 元票也需要确认支付。
- **可能的失败情况**：
  - 场次或票种不存在：`404 NOT_FOUND`
  - 名额不足：`409 TICKET_SOLD_OUT`
  - 同一用户对同一场次已有有效订单/报名：`409 ALREADY_ENROLLED`
  - 场次已截止或未发布：`422 INVALID_REQUEST`

该设计沿用 phase3 中的“报名占位 → 未支付订单 → 确认模拟支付 → 电子票”业务流程，并结合 `Idempotency-Key` 防止重复提交。

## 三、Docker 构建与运行

### 3.1 Dockerfile

```dockerfile
# 编译阶段：使用评测机离线提供的 Maven/JDK 21 基础镜像，仅调用 javac，无第三方依赖。
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY src /build/src
RUN mkdir -p /build/classes \
    && find /build/src -name '*.java' > /build/sources.txt \
    && javac -encoding UTF-8 -d /build/classes @/build/sources.txt

# 运行阶段：使用评测机离线提供的 JRE 21 基础镜像。
FROM eclipse-temurin:21-jre
WORKDIR /app
ENV DATA_DIR=/data \
    PORT=8080
COPY --from=build /build/classes /app/classes
RUN mkdir -p /data && chmod 1777 /data

VOLUME ["/data"]
EXPOSE 8080

CMD ["java", "-Xms16m", "-Xmx128m", "-XX:MaxMetaspaceSize=64m", \
     "-XX:ReservedCodeCacheSize=32m", "-XX:ActiveProcessorCount=1", \
     "-XX:+UseSerialGC", "-Xss256k", "-cp", "/app/classes", "lab5.Main"]
```

- **基础镜像**：
  - 构建阶段：`maven:3.9-eclipse-temurin-21`（评测机离线提供，只使用其中的 JDK `javac`，不访问网络）
  - 运行阶段：`eclipse-temurin:21-jre`（评测机离线提供）
- **依赖安装**：无第三方依赖，不需要 Maven 仓库、wheel 或其他联网安装；仅使用 JDK 标准库（`com.sun.net.httpserver`、`java.nio.file` 等）
- **默认启动命令**：通过 `CMD` 启动 `lab5.Main`，监听 `0.0.0.0:8080`
- **服务监听端口**：`8080`（可通过 `PORT` 环境变量覆盖，评测使用默认 8080）
- **`/data` 用途**：保存 `state.json`（账号、角色/状态、密码哈希、会话令牌摘要、初始化标记、ID 计数器和业务记录）。容器可删除重建，但同一 `/data` 卷内数据保留。
- **JVM 资源控制**：配合评测机 512 MiB / 0.75 核 / 128 线程限制，限制堆、元空间、代码缓存、线程栈，并使用单线程感知和 SerialGC。
- **初始化令牌**：由容器环境变量 `COURSE_BOOTSTRAP_TOKEN` 注入，不写入镜像或提交包。

### 3.2 离线依赖与源码 ZIP

本方案源码只有 `phase5/code/src/lab5/*.java`，没有外部依赖。提交包中的 `code/` 包含：

```text
code/
├── Dockerfile
└── src/
    └── lab5/
        ├── ApiException.java
        ├── ApiServer.java
        ├── Json.java
        ├── Main.java
        ├── Passwords.java
        └── Store.java
```

不需要打包本地测试数据 `state.json`、编译产物 `classes/`、日志或任何密钥。

### 3.3 构建和启动命令（结果待补充）

```sh
docker build --network=none --pull=false -t lab5:local .
docker run -d --name lab5-local -p 127.0.0.1:8080:8080 \
  --mount source=lab5-data,target=/data \
  -e COURSE_BOOTSTRAP_TOKEN \
  lab5:local
curl -i http://127.0.0.1:8080/v1/ready
```

预期就绪响应：

```json
{"ready":true,"contract":"common-v1","project":"events","initialized":false}
```

> **待补充**：本地 Docker 基础镜像未缓存且当前网络无法连接 Docker Hub，尚未完成本机镜像构建；已提交线上平台/完成本地 Docker 后，在此补上构建输出和就绪检查截图及回执编号。

## 四、接口自测

### 4.1 测试环境

- 终端：Windows PowerShell（JDK 17 本地编译运行；与容器内 Java 21 语法兼容）
- 本地启动方式：命令行运行 `lab5.Main`，`DATA_DIR` 指向临时空目录，`COURSE_BOOTSTRAP_TOKEN` 使用本地测试固定值
- 完整可复制命令见 `phase5/docs/local-testing-commands.md`
- 截图时需遮蔽：初始化令牌、登录令牌、密码

![
](image.png)

![alt text](image-1.png)


![alt text](image-2.png)

![alt text](image-3.png)

![alt text](image-4.png)

![alt text](image-5.png)

![alt text](image-6.png)

![alt text](image-7.png)![alt text](image-8.png)

![alt text](image-9.png)

![alt text](image-10.png)

![alt text](image-11.png)![alt text](image-12.png)

![alt text](image-13.png)

![alt text](image-14.png)

![alt text](image-15.png)

![alt text](image-16.png)

![alt text](image-17.png)

![alt text](image-18.png)

![alt text](image-19.png)

![alt text](image-20.png)

![alt text](image-21.png)

![alt text](image-22.png)

![alt text](image-23.png)


### 4.2 场景一：空库初始化与登录

预期结果：

| 步骤 | 操作 | 预期结果 | 实际结果 | 截图 |
| --- | --- | --- | --- | --- |
| 1 | 空库 `GET /v1/ready` | `200`，`initialized:false` | 待填写 | 待截图 |
| 2 | 空库合法登录 | `401 INVALID_CREDENTIALS` | 待填写 | 待截图 |
| 3 | 初始化前合法注册 | `409 NOT_INITIALIZED` | 待填写 | 待截图 |
| 4 | 缺少初始化令牌调用 bootstrap | `401 UNAUTHENTICATED` + `WWW-Authenticate: Bearer` | 待填写 | 待截图 |
| 5 | 正确令牌 `POST /v1/bootstrap` | `201`，显示“课程业务管理员”、角色 `admin`、状态 `active` | 待填写 | 待截图 |
| 6 | 再查 `/v1/ready` | `200`，`initialized:true` | 待填写 | 待截图 |
| 7 | 管理员登录并 `GET /v1/me` | `200`；初始化响应、登录 `user`、`/v1/me` 的五个字段逐项一致 | 待填写 | 待截图 |

### 4.3 场景二：普通账号与权限

预期结果：

| 步骤 | 操作 | 预期结果 | 实际结果 | 截图 |
| --- | --- | --- | --- | --- |
| 1 | 注册 `trial_buyer` | `201`，`role=participant`，`status=active`，省略显示名时为用户名 | 待填写 | 待截图 |
| 2 | 使用相同用户名再次注册 | `409 USERNAME_TAKEN` | 待填写 | 待截图 |
| 3 | 普通账号登录两次 | 两次均 `200`，签发不同 `accessToken` | 待填写 | 待截图 |
| 4 | 普通账号访问 `GET /v1/accounts` | `403 FORBIDDEN` | 待填写 | 待截图 |
| 5 | 管理员访问 `GET /v1/accounts` | `200`，包含全部账号，ID ASCII 升序 | 待填写 | 待截图 |
| 6 | 登出普通账号 A | `204` 空正文；A 再访问 `/v1/me` 返回 `401`，B 仍返回 `200` | 待填写 | 待截图 |

### 4.4 场景三：业务记录与权限

预期结果：

| 步骤 | 操作 | 预期结果 | 实际结果 | 截图 |
| --- | --- | --- | --- | --- |
| 1 | 管理员新增 `{"value":990}` 和 `{"value":350}` | 两次均 `201`，得到两个不同 ID | 待填写 | 待截图 |
| 2 | 管理员/普通用户查询列表与详情 | `200`，列表包含两条记录，金额正确 | 待填写 | 待截图 |
| 3 | 普通用户尝试新增、修改、删除 | 三次均 `403 FORBIDDEN`，列表数据不变 | 待填写 | 待截图 |
| 4 | 管理员提交 `{}`、`{"value":9.9}`、含未知字段 | `422 INVALID_REQUEST` | 待填写 | 待截图 |
| 5 | 管理员将第一条修改为 `{"value":1200}` | `200`，详情和列表读回 1200 | 待填写 | 待截图 |
| 6 | 管理员删除第二条 | `204` 空正文；再次查询该 ID 返回 `404 NOT_FOUND`，列表只剩第一条 1200 | 待填写 | 待截图 |

### 4.5 重启持久化补充测试（对应同卷重建）

预期结果：

| 步骤 | 操作 | 预期结果 | 实际结果 | 截图 |
| --- | --- | --- | --- | --- |
| 1 | 停止并重新启动 Java 服务，复用同一个 `DATA_DIR` | `/v1/ready` 仍为 `200` 且 `initialized:true` | 待填写 | 待截图 |
| 2 | 使用原管理员用户名密码重新登录 | `200`，账号信息不变 | 待填写 | 待截图 |
| 3 | 查询业务列表和已删除的 ID | 第一条仍为 1200，列表不含已删除记录，已删除 ID 详情返回 `404` | 待填写 | 待截图 |

### 4.6 本地进程自测记录（非 Docker）

已执行的本地验证（仅作为代码逻辑证据，不代替容器重建验证）：

- 使用 JDK 17 编译通过（`-Xlint:all` 无警告）
- 运行 `python phase5/judge/lab5.py --port <端口> --skip-restart`：
  - `SET`、`P0`、`P1`、`P2`、`P3`、`P4` 全部 `PASS`
  - `P5` 因 `--skip-restart` 显示 `SKIP`（5/6）
- 额外边界自测通过：400/401/403/404/409/415/422 状态码、查询参数校验、并发初始化仅一个 201、并发同名注册仅一个 201、重启同数据目录持久化、`value` 边界值、`413` 后状态保持等

> **待补充**：线上评测平台回执截图/编号，以及本地 Docker 镜像构建证据（如有）。

## 五、问题记录与结果分析（可选）

1. **问题**：本机无法从 Docker Hub 拉取评测机预置基础镜像，本地 Docker 构建暂时无法执行。  
   **处理**：使用与容器内一致的 Java 17 语法在本机 JDK 17 编译运行，并先通过离线评测器的本机端口模式验证接口逻辑；容器构建改由课程线上评测平台完成并保存回执。  
   **结果**：本机公开样例 SET、P0–P4 通过；容器构建与 P5 同卷重建等待线上回执补充。

2. **问题**：PowerShell `Compress-Archive` 生成的 ZIP 条目使用反斜杠路径，网站上传校验提示 ZIP 路径不合法。  
   **处理**：改用 Python `zipfile` 写入标准 `/` 路径，ZIP 根目录直接包含 `Dockerfile` 与 `src/`。  
   **结果**：路径格式符合平台上传要求。

3. **设计说明**：持久化采用整状态快照写入临时文件、`fsync` 后原子替换 `/data/state.json`；写入失败时保持原内存状态不变，进程在响应前已完成落盘，降低容器被强制停止时数据不一致的风险。

## 六、提交清单

- [ ] `report.pdf`（由本草稿整理导出）
- [ ] `code/Dockerfile`
- [ ] `code/src/lab5/*.java`
- [ ] 实验报告中的自测截图（遮蔽密码和令牌）
- [ ] 线上平台评测回执截图（可选/建议附上）
