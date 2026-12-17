# 实验五 API 设计与 Docker 容器化

**实验报告**

- 学号：241220089
- 姓名：蔡杨杨

## 一、项目概况

本项目为“活动票务与报名系统”，对应实验五公共契约中的 `events` 项目。前序实验已经完成了基于 Vue 3、Java Spring Boot、MySQL 和 Redis 的管理系统与用户购票流程。

实验五要求将公共的账号相关操作和业务记录操作从原有系统中独立出来，通过 HTTP 接口提供服务，并完成 Docker 容器化。本项目在 `phase5/code/` 下实现了一个不依赖外部服务的轻量 Java 服务：

- **开发语言**：Java（源码使用 Java 17 语法，可在 Java 17 / Java 21 环境运行）
- **第三方依赖**：无，仅使用 JDK 标准库（`com.sun.net.httpserver`、`java.nio.file`、`javax.crypto` 等）
- **数据存储**：`/data/state.json` 文件持久化。每次写操作在进程内加锁，复制完整状态后写入临时文件，执行 `fsync`，再通过原子替换更新正式文件，返回响应前完成落盘；容器删除重建并复用原 `/data` 卷后账号、初始化状态、会话和业务记录仍然保留。
- **项目角色**：
  - `participant`：普通注册默认角色（参与者）
  - `admin`：业务管理员
  - `organizer`、`checker`：本项目支持的可选角色，可由管理员通过权限接口授予
- **已实现接口**：
  - 系统与账号：`GET /v1/ready`、`POST /v1/bootstrap`、`POST /v1/accounts`、`GET /v1/accounts`、`POST /v1/auth/login`、`POST /v1/auth/logout`、`GET /v1/me`、`PUT /v1/accounts/{accountId}/access`
  - 业务记录：`POST /v1/item`、`GET /v1/item`、`PATCH /v1/item`、`DELETE /v1/item`

代码结构：

```text
code/
├── Dockerfile
└── src/
    └── lab5/
        ├── Main.java           启动入口、监听 0.0.0.0:8080
        ├── ApiServer.java      路由、认证、权限、参数校验与响应
        ├── Store.java          状态模型与 /data/state.json 原子持久化
        ├── Json.java           严格 JSON 解析与序列化
        ├── Passwords.java      PBKDF2-HMAC-SHA256 加盐密码哈希
        └── ApiException.java   统一错误响应
```

## 二、API 设计与实现

### 2.1 认证、权限与错误响应

- 初始化令牌由环境变量 `COURSE_BOOTSTRAP_TOKEN` 注入，只用于 `POST /v1/bootstrap`，不写入镜像。
- 登录成功返回随机 `accessToken`（32 字节随机值的无填充 Base64URL 编码）和固定 `tokenType: "Bearer"`；服务端只保存令牌的 SHA-256 摘要。
- 同一账号多次登录签发不同令牌，登出只撤销当前请求携带的令牌；修改账号角色或状态时撤销该账号全部旧令牌。
- 密码使用带独立随机盐的 PBKDF2-HMAC-SHA256 哈希保存，响应和错误正文不返回密码、哈希或令牌。
- 受保护接口按顺序执行：验证 Bearer 令牌（401）→ 检查角色权限（403）→ 校验请求参数/正文（400/415/422）→ 处理业务。
- 错误响应为只包含 `code` 和 `message` 的 UTF-8 JSON 对象；401 响应带 `WWW-Authenticate` 头（保护接口为 `Bearer`，登录接口为 `CourseLogin realm="common-v1"`）。
- 严格 JSON 解析拒绝重复对象键、非法常量和未转义控制字符；对超过正文上限的请求返回 413 且不修改任何数据。

### 2.2 以 `POST /v1/item` 为例

`POST /v1/item` 用于管理员新增一条活动票务业务记录。

| 项目 | 说明 |
| --- | --- |
| 方法与路径 | `POST /v1/item` |
| 权限 | 请求头 `Authorization: Bearer <accessToken>`，当前账号角色必须为 `admin`；普通角色返回 `403 FORBIDDEN` |
| 请求头 | `Content-Type: application/json`，UTF-8 编码 |
| 请求字段 | `value`：必填，整数金额（单位：分），范围 `0`～`1000000`（含两端） |
| `value` 对应业务字段 | 活动票务中的**票种价格（分）**，例如 `990` 表示 9.90 元，`0` 表示免费票 |
| 其余参数补齐 | 记录 `id` 由服务端生成并保证唯一、删除后不复用；本实验的公共记录只保存契约要求的金额，实际业务中可由业务层按需补齐默认活动、场次、票种名称和名额等关联数据 |
| 成功响应 | `201 Created`，返回新记录标识，例如 `{"id":"I1"}` |
| 失败情况示例 | 缺少 `value`（提交 `{}`）返回 `422 INVALID_REQUEST`；`value` 为小数、字符串、布尔值或越界返回 `422`；普通账号调用返回 `403`；未登录返回 `401`；损坏 JSON 或重复键返回 `400 INVALID_JSON`；非 JSON 媒体类型返回 `415 UNSUPPORTED_MEDIA_TYPE` |

HTTP 入口没有在前端或路由层实现库存和权限判断，而是把请求交给统一校验与业务处理流程：

1. `ApiServer` 先验证 Bearer 令牌并检查 `admin` 角色；
2. 校验 `POST /v1/item` 不接受查询参数，校验媒体类型并严格解析 JSON；
3. `parseItemBody` 检查 `value` 字段是否存在，再把 JSON 数字按整数金额语义校验（接受 `990`、`990.0`、`0`、`1000000`，拒绝 `9.9`、`1000001`、负数、字符串、布尔值、`null`）；
4. `Store.write` 在锁内复制状态，递增记录计数器生成稳定 ID，写入记录并原子落盘；
5. 成功返回 `201 {"id": ...}`，任何校验失败或写入失败都不会改变已有记录。

### 2.3 另选业务动作设计：活动报名

结合活动票务与报名系统，另设计一个业务动作：

- **业务动作**：参与者本人报名活动场次并占用名额
- **方法与路径**：`POST /v1/enrollments`
- **权限**：需要有效 Bearer 登录令牌，角色为 `participant`
- **请求字段**：
  - `sessionId`：场次 ID，必填字符串
  - `ticketTypeId`：票种 ID，必填字符串
  - `quantity`：报名张数，整数，当前限制为 1
  - 请求头携带 `Idempotency-Key` 防止重复提交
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

成功后的流程为：先创建未支付订单并占用名额，用户确认模拟支付后生成电子票；0 元票同样需要确认支付。业务规则复用 phase3 的“本人报名 → 未支付订单 → 确认模拟支付 → 电子票”流程。

- **可能的失败情况**：
  - 场次或票种不存在：`404 NOT_FOUND`
  - 名额不足：`409 TICKET_SOLD_OUT`
  - 同一用户对同一场次已有有效报名/订单：`409 ALREADY_ENROLLED`
  - 场次未发布或报名已截止：`422 INVALID_REQUEST`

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

### 3.2 说明

- **基础镜像**：
  - 编译阶段使用 `maven:3.9-eclipse-temurin-21`（评测机预置的 Java 编译镜像，包含 Temurin JDK 21）
  - 运行阶段使用 `eclipse-temurin:21-jre`（评测机预置的 Java 运行镜像）
- **依赖安装与离线准备**：项目只使用 JDK 标准库，没有 Maven 依赖项目、wheel 或 npm 包；Dockerfile 只调用基础镜像中的 `javac` 和 `java`，不需要联网安装任何依赖，因此在 `--network=none --pull=false` 条件下可完成构建。
- **默认启动命令**：`CMD` 启动 `lab5.Main`；程序监听 `0.0.0.0:8080`，`PORT` 可覆盖端口。
- **服务监听端口**：`8080`。
- **`/data` 用途**：声明为数据卷，保存 `state.json`（账号、角色与状态、密码哈希、令牌摘要、初始化标记、ID 计数器、业务记录）。容器可删除重建，重新挂载同一 `/data` 卷后状态仍在；每次评测使用全新空卷时从 `initialized:false` 开始。
- **资源控制**：限制堆 `-Xmx128m`、元空间、代码缓存和线程栈，使用 `-XX:ActiveProcessorCount=1` 与 SerialGC，以适应评测机 512 MiB 内存、0.75 核 CPU 和 128 线程的限制。
- **初始化令牌**：运行时由 `-e COURSE_BOOTSTRAP_TOKEN` 注入，不打包进镜像。

### 3.3 源码 ZIP 中包含的运行必需文件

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

### 3.4 构建、启动与就绪检查命令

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

### 3.5 线上评测平台构建与运行结果

本机没有缓存评测机基础镜像且网络无法连接 Docker Hub，无法在本机完成 Docker 构建；因此按实验要求将纯代码包 `lab5-code.zip`（根目录包含 `Dockerfile` 和 `src/`）上传到课程在线评测平台。平台按 `linux/amd64` 离线构建镜像、启动容器并完成就绪检查和公开用例验证，实际回执如下。

**回执基本信息**

| 项目 | 结果 |
| --- | --- |
| 回执编号 | `28057df3dd338fdf8dea1e07` |
| 评测类型 | 公开练习（学生：241220089） |
| 项目识别 | 活动票务与报名（`events`） |
| 提交文件 | `lab5-code.zip` |
| 源码 SHA-256 | `573d2ac68ef187ad63f56774ea4694fbc15e79c05d9f4da0ba51b6c077d614c3` |
| 冻结评测包 | `common-v1+061be47f66fb9a393354` |
| 任务状态 | 已完成（`COMPLETED`） |
| 容器架构 | `linux/amd64` |
| 离线构建配置 | `offline-files`（Docker 29.10.1 / BuildKit v0.35.1） |
| 构建出的应用镜像 | `sha256:373ae9231b16e0eafc95c66e1026fa16d2b3a8901879d97baecc8b8999dfb51b` |
| 持久化卷 | `/data`（应用内存限制 512 MiB） |

**平台运行及就绪检查实际结果**

| 步骤 | 预期 HTTP 状态 | 实际 HTTP 状态 | 结果 |
| --- | --- | --- | --- |
| 就绪检查 `GET /v1/ready` | 200 | 200 | 通过 |
| 通过 API 创建初始管理员 `POST /v1/bootstrap` | 201 | 201 | 通过 |
| 确认初始化已完成 | 200 | 200 | 通过 |
| 管理员登录 `POST /v1/auth/login` | 200 | 200 | 通过 |
| 读取当前身份 `GET /v1/me` | 200 | 200 | 通过 |

**平台公开用例实际结果（6/6 全部通过）**

| 用例 | 检查内容 | 预期 | 实际 |
| --- | --- | --- | --- |
| P0 | 管理员错密与复登（错密 401，复登 200） | PASS | PASS |
| P1 | 创建账号、登录、读取身份与登出 | PASS | PASS |
| P2 | 查看账号列表与授权更新、重新登录 | PASS | PASS |
| P3 | 新增 990 分和 350 分记录、查询列表与详情 | PASS | PASS |
| P4 | 修改记录金额为 1200、删除第二条、读取列表 | PASS | PASS |
| P5 | 删除并重建容器、复用 `/data` 卷后登录、读身份与记录列表 | PASS | PASS |

**评测回执页面截图**

![评测平台回执列表：状态已完成](image-24.png)

![公开练习报告：P0–P5 全部通过，回执 28057df3dd338fdf8dea1e07](image-25.png)

以上平台回执证明：镜像离线构建成功、容器默认入口启动并监听 `0.0.0.0:8080`、`/v1/ready` 返回 `200`、空库初始化和管理员流程正常，且删除并重建容器复用 `/data` 卷后数据和会话状态保持（P5 通过）。

## 四、接口自测

### 4.1 测试环境与说明

- 终端：Windows PowerShell；本机使用 `D:\javajdk17` 编译运行 Java 服务（源码兼容 Java 17，容器内使用 Java 21）
- 本地启动方式：`DATA_DIR` 指向临时空目录，`COURSE_BOOTSTRAP_TOKEN` 使用本地测试固定假令牌
- 请求工具：PowerShell 中统一定义的 `Call-Api` 函数，输出 HTTP 状态码、`WWW-Authenticate` 头和格式化 JSON
- 测试数据：管理员 `course_admin`，普通账号 `trial_buyer`，业务记录 `I1`、`I2`

已经按照实验手册要求对密码/token令牌等内容进行脱敏打码。
### 4.2 场景一：空库初始化与登录

#### 步骤 1：空库就绪检查

执行命令：

```powershell
Call-Api -Method GET -Path '/v1/ready'
```

预期：`200`，`initialized:false`。  
实际：`HTTP 200 OK`，返回 `ready:true`、`contract:"common-v1"`、`project:"events"`、`initialized:false`，符合预期。

![空库就绪检查：initialized 为 false](image.png)

#### 步骤 2：空库合法登录

执行命令：

```powershell
Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"course_admin","password":"Course#2027"}'
```

预期：`401 INVALID_CREDENTIALS`。  
实际：`HTTP 401 Unauthorized`，错误码 `INVALID_CREDENTIALS`，并返回登录认证挑战 `WWW-Authenticate: CourseLogin realm="common-v1"`，符合预期。

![空库登录返回 401 INVALID_CREDENTIALS](image-1.png)

#### 步骤 3：初始化前普通注册

执行命令：

```powershell
Call-Api -Method POST -Path '/v1/accounts' -Json '{"username":"trial_buyer","password":"Course#2027"}'
```

预期：`409 NOT_INITIALIZED`。  
实际：`HTTP 409 Conflict`，错误码 `NOT_INITIALIZED`，消息“系统尚未初始化”，符合预期。

![初始化前注册返回 409 NOT_INITIALIZED](image-2.png)

#### 步骤 4：缺少初始化令牌调用 bootstrap

执行命令：

```powershell
Call-Api -Method POST -Path '/v1/bootstrap' -Json '{"username":"course_admin","password":"Course#2027"}'
```

预期：`401 UNAUTHENTICATED` 且携带 `WWW-Authenticate: Bearer`。  
实际：`HTTP 401 Unauthorized`，错误码 `UNAUTHENTICATED`，响应头包含 `WWW-Authenticate: Bearer`，符合预期。

![缺少初始化令牌返回 401 UNAUTHENTICATED](image-3.png)

#### 步骤 5：创建初始业务管理员

执行命令：

```powershell
$bootstrapBody = Call-Api -Method POST -Path '/v1/bootstrap' -Token $BootstrapToken -Json '{"username":"course_admin","password":"Course#2027"}'
$admin = $bootstrapBody | ConvertFrom-Json
$admin | ConvertTo-Json -Depth 10
```

预期：`201`，显示名固定为“课程业务管理员”，角色 `admin`，状态 `active`。  
实际：`HTTP 201 Created`，返回：

```json
{
  "id": "acc_00000001",
  "username": "course_admin",
  "displayName": "课程业务管理员",
  "role": "admin",
  "status": "active"
}
```

符合预期。

![创建初始管理员返回 201](image-4.png)

#### 步骤 6：初始化后再次检查就绪

执行命令：

```powershell
Call-Api -Method GET -Path '/v1/ready'
```

预期：`200`，`initialized:true`。  
实际：`HTTP 200 OK`，`initialized:true`，其余字段不变，符合预期。

![初始化后就绪检查：initialized 为 true](image-5.png)

#### 步骤 7：管理员登录并查询当前身份，核对三次返回一致

执行命令：

```powershell
$loginBody = Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"course_admin","password":"Course#2027"}'
$login = $loginBody | ConvertFrom-Json
$adminToken = $login.accessToken
$login.user | ConvertTo-Json -Depth 10

$meBody = Call-Api -Method GET -Path '/v1/me' -Token $adminToken
$me = $meBody | ConvertFrom-Json

[PSCustomObject]@{
    field               = 'id / username / displayName / role / status'
    bootstrap_id        = $admin.id
    login_id            = $login.user.id
    me_id               = $me.id
    bootstrap_username  = $admin.username
    login_username      = $login.user.username
    me_username         = $me.username
    bootstrap_display   = $admin.displayName
    login_display       = $login.user.displayName
    me_display          = $me.displayName
    bootstrap_role      = $admin.role
    login_role          = $login.user.role
    me_role             = $me.role
    bootstrap_status    = $admin.status
    login_status        = $login.user.status
    me_status           = $me.status
} | Format-List
```

预期：登录返回 `200`，`/v1/me` 返回 `200`，初始化响应、登录回执 `user`、`/v1/me` 的五个字段逐项一致。  
实际：登录返回 `HTTP 200 OK`，令牌类型 `Bearer`；对比输出显示三次的 `id` 均为 `acc_00000001`、`username` 均为 `course_admin`、`displayName` 均为“课程业务管理员”、`role` 均为 `admin`、`status` 均为 `active`，完全一致，符合预期。

![管理员登录返回 200](image-6.png)

![组装三次响应字段对比输出](image-7.png)

![bootstrap、登录、/v1/me 五个字段逐项一致](image-8.png)

### 4.3 场景二：普通账号与权限

#### 步骤 1：注册普通账号

执行命令：

```powershell
$regBody = Call-Api -Method POST -Path '/v1/accounts' -Json '{"username":"trial_buyer","password":"Course#2027"}'
$buyer = $regBody | ConvertFrom-Json
$buyer | ConvertTo-Json -Depth 10
```

预期：`201`，默认角色 `participant`，状态 `active`，省略显示名时取用户名。  
实际：`HTTP 201 Created`，返回 `id:"acc_00000002"`、`username:"trial_buyer"`、`displayName:"trial_buyer"`、`role:"participant"`、`status:"active"`，符合预期。

![注册普通账号返回 201](image-9.png)

#### 步骤 2：重复注册

执行命令：

```powershell
Call-Api -Method POST -Path '/v1/accounts' -Json '{"username":"trial_buyer","password":"Other#2027"}'
```

预期：`409 USERNAME_TAKEN`。  
实际：`HTTP 409 Conflict`，错误码 `USERNAME_TAKEN`，消息“用户名已被注册”，符合预期。

![重复注册返回 409 USERNAME_TAKEN](image-10.png)

#### 步骤 3：普通账号登录两次，取得独立令牌 A、B

执行命令：

```powershell
$buyerLoginA = Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"trial_buyer","password":"Course#2027"}'
$buyerA = $buyerLoginA | ConvertFrom-Json
$buyerLoginB = Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"trial_buyer","password":"Course#2027"}'
$buyerB = $buyerLoginB | ConvertFrom-Json
$buyerToken = $buyerB.accessToken
Write-Host ("两个令牌不同: " + ($buyerA.accessToken -ne $buyerB.accessToken))
```

预期：两次均 `200`，签发不同 `accessToken`。  
实际：两次均 `HTTP 200 OK`，控制台输出“两个令牌不同: True”，符合预期。

![普通账号第一次登录返回 200](image-11.png)

![普通账号第二次登录返回 200，两个令牌不同](image-12.png)

#### 步骤 4：普通账号访问账号列表

执行命令：

```powershell
Call-Api -Method GET -Path '/v1/accounts' -Token $buyerA.accessToken
```

预期：`403 FORBIDDEN`。  
实际：`HTTP 403 Forbidden`，错误码 `FORBIDDEN`，消息“无权执行该操作”，符合预期。

![普通账号读取账号列表返回 403 FORBIDDEN](image-13.png)

#### 步骤 5：管理员访问账号列表

执行命令：

```powershell
Call-Api -Method GET -Path '/v1/accounts' -Token $adminToken
```

预期：`200`，包含全部账号，按 ID 的 ASCII 字典序升序。  
实际：`HTTP 200 OK`，`items` 中依次为 `acc_00000001`（`course_admin`，`admin`）和 `acc_00000002`（`trial_buyer`，`participant`），顺序正确，字段符合约定，符合预期。

![管理员读取账号列表返回 200](image-14.png)

#### 步骤 6：登出 A 后令牌失效，B 仍有效

执行命令：

```powershell
Call-Api -Method POST -Path '/v1/auth/logout' -Token $buyerA.accessToken
Call-Api -Method GET -Path '/v1/me' -Token $buyerA.accessToken
Call-Api -Method GET -Path '/v1/me' -Token $buyerB.accessToken
```

预期：登出返回 `204` 空正文；A 再访问 `/v1/me` 返回 `401`；B 仍返回 `200`。  
实际：

- 登出：`HTTP 204 No Content`，输出 `(empty body)`；
- A 查询身份：`HTTP 401 Unauthorized`，`WWW-Authenticate: Bearer`，错误码 `UNAUTHENTICATED`；
- B 查询身份：`HTTP 200 OK`，返回 `trial_buyer` 账号信息。

符合预期。

![登出 A 后 A 返回 401，B 仍返回 200](image-15.png)

### 4.4 场景三：业务记录与权限

#### 步骤 1：管理员新增两条记录

执行命令：

```powershell
$item1Body = Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":990}'
$item1 = $item1Body | ConvertFrom-Json
$item2Body = Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":350}'
$item2 = $item2Body | ConvertFrom-Json
Write-Host ("第一条 ID: " + $item1.id)
Write-Host ("第二条 ID: " + $item2.id)
```

预期：两次均 `201`，生成两个不同 ID。  
实际：第一次 `HTTP 201 Created` 返回 `{"id":"I1"}`；第二次 `HTTP 201 Created` 返回 `{"id":"I2"}`；控制台输出第一条 ID 为 `I1`、第二条 ID 为 `I2`，符合预期。

![管理员新增两条业务记录，返回 I1 和 I2](image-16.png)

#### 步骤 2：管理员查询列表和详情

执行命令：

```powershell
Call-Api -Method GET -Path '/v1/item' -Token $adminToken
Call-Api -Method GET -Path "/v1/item?id=$($item1.id)" -Token $adminToken
```

预期：`200`，列表包含 `I1:990`、`I2:350`，详情 `I1` 为 990。  
实际：列表和详情均 `HTTP 200 OK`，列表返回 `{"items":[{"id":"I1","value":990},{"id":"I2","value":350}]}`，详情返回 `{"id":"I1","value":990}`，符合预期。

![管理员查询业务记录列表和详情](image-17.png)

#### 步骤 3：普通用户查询列表和详情

执行命令：

```powershell
Call-Api -Method GET -Path '/v1/item' -Token $buyerToken
Call-Api -Method GET -Path "/v1/item?id=$($item1.id)" -Token $buyerToken
```

预期：普通用户可读取列表和单条详情，均 `200`。  
实际：均 `HTTP 200 OK`，列表包含 `I1:990`、`I2:350`，详情 `I1` 为 990，符合预期。

![普通用户查询业务记录列表和详情](image-18.png)

#### 步骤 4：普通用户尝试新增、修改、删除

执行命令：

```powershell
Call-Api -Method POST -Path '/v1/item' -Token $buyerToken -Json '{"value":100}'
Call-Api -Method PATCH -Path "/v1/item?id=$($item1.id)" -Token $buyerToken -Json '{"value":100}'
Call-Api -Method DELETE -Path "/v1/item?id=$($item1.id)" -Token $buyerToken
```

预期：三次写入均 `403 FORBIDDEN`，数据不变。  
实际：新增、修改、删除三次均返回 `HTTP 403 Forbidden`，错误码 `FORBIDDEN`；随后管理员查询列表仍为 `I1:990`、`I2:350`，普通用户修改被拒绝且原数据保持不变，符合预期。

![普通用户尝试新增、修改、删除均返回 403 FORBIDDEN](image-19.png)

![普通用户写入被拒后管理员确认记录未改变](image-20.png)

#### 步骤 5：管理员提交非法业务记录

执行命令：

```powershell
Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{}'
Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":9.9}'
Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":1000001}'
Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":990,"extra":1}'
```

预期：均返回 `422 INVALID_REQUEST`。  
实际：

- `{}`：`HTTP 422 Unprocessable Entity`（PowerShell 显示 `HTTP 422`），`INVALID_REQUEST`，消息“缺少字段 value”；
- `{"value":9.9}`：`422 INVALID_REQUEST`，消息“value 必须为整数金额”；
- `{"value":1000001}`：`422 INVALID_REQUEST`，消息“value 超出允许范围”；
- `{"value":990,"extra":1}`：`422 INVALID_REQUEST`，消息“请求包含未声明字段”。

四条均符合预期，失败请求未新增记录。

![管理员提交缺字段、非整数、越界、未知字段记录均返回 422](image-21.png)

#### 步骤 6：管理员修改第一条为 1200 分

执行命令：

```powershell
Call-Api -Method PATCH -Path "/v1/item?id=$($item1.id)" -Token $adminToken -Json '{"value":1200}'
Call-Api -Method GET -Path "/v1/item?id=$($item1.id)" -Token $adminToken
Call-Api -Method GET -Path '/v1/item' -Token $adminToken
```

预期：修改返回 `200`，详情和列表读回 `I1:1200`，`I2` 仍为 350。  
实际：修改返回 `HTTP 200 OK`，`{"id":"I1","value":1200}`；详情为 `I1:1200`；列表为 `{"items":[{"id":"I1","value":1200},{"id":"I2","value":350}]}`，符合预期。

![管理员将 I1 修改为 1200，详情和列表读回新金额](image-22.png)

#### 步骤 7：管理员删除第二条

执行命令：

```powershell
Call-Api -Method DELETE -Path "/v1/item?id=$($item2.id)" -Token $adminToken
Call-Api -Method GET -Path "/v1/item?id=$($item2.id)" -Token $adminToken
Call-Api -Method PATCH -Path "/v1/item?id=$($item2.id)" -Token $adminToken -Json '{"value":100}'
Call-Api -Method GET -Path '/v1/item' -Token $adminToken
```

预期：删除返回 `204` 空正文；之后查询、修改已删除 ID 返回 `404 NOT_FOUND`；列表只剩 `I1:1200`。  
实际：

- 删除：`HTTP 204 No Content`，输出 `(empty body)`；
- 查询 `I2`：`HTTP 404 Not Found`，`NOT_FOUND`，消息“业务记录不存在”；
- 修改 `I2`：`HTTP 404 Not Found`，`NOT_FOUND`；
- 列表：`HTTP 200 OK`，返回 `{"items":[{"id":"I1","value":1200}]}`。

符合预期。

![管理员删除 I2 返回 204，删除后查询和修改返回 404，列表只剩 I1](image-23.png)

### 4.5 重启持久化补充测试

本地三组手工截图聚焦手册要求的基础场景，未单独截取重启过程；
容器级“删除并重建容器、复用同一 `/data` 卷”的验证由线上评测平台完成。回执 `28057df3dd338fdf8dea1e07` 中 P5“同卷重建与读回”实际结果为 PASS，包含以下四个步骤均通过：

| P5 步骤 | 预期 HTTP | 实际 HTTP | 结果 |
| --- | --- | --- | --- |
| 重建后就绪检查 | 200 | 200 | 通过 |
| 使用原管理员凭据重新登录 | 200 | 200 | 通过 |
| 读取当前身份 | 200 | 200 | 通过 |
| 读取业务记录列表 | 200 | 200 | 通过 |



### 4.6 本地自动化自测记录

- 本地自动化自测通过：400/401/403/404/409/415/422 状态码与错误码、未知/重复/空查询参数、`value` 边界与非整数输入、并发 bootstrap 仅一个成功、并发同名注册仅一个成功、超大请求体返回 413 后状态保持、重启同数据目录持久化等。
- 上述本地测试证明接口和持久化逻辑正确；评测机上的离线 Docker 构建和同卷重建验证已由 3.5 节的平台回执确认通过。

## 五、问题记录与结果分析

1. **本地 Docker 基础镜像无法获取**
   - **现象**：本机 Docker 没有缓存 `maven:3.9-eclipse-temurin-21` 和 `eclipse-temurin:21-jre`，当前网络访问 Docker Hub 被拒绝，无法在本机执行 `docker build --network=none --pull=false`。
   - **处理**：使用本机 JDK 17 编译运行 Java 服务，并通过离线评测器的本机端口模式完成接口自测；Dockerfile 按评测机预置基础镜像编写，改由课程线上评测平台执行离线构建和容器重建测试。
   - **结果**：线上平台回执 `28057df3dd338fdf8dea1e07` 状态为已完成，镜像离线构建、启动、就绪检查及 P0–P5 全部通过，其中 P5 验证同卷重建后数据保留。详细记录见 3.5 节。

2. **PowerShell 生成 ZIP 路径不合法**
   - **现象**：使用 `Compress-Archive` 生成的纯代码 ZIP 上传时提示 ZIP 路径、目录深度或条目数量超出限制。
   - **排查**：检查 ZIP 二进制条目，发现 `Compress-Archive` 将条目名写成了 `src\lab5\ApiServer.java` 等反斜杠路径，不符合平台校验要求的标准 `/` 路径。
   - **处理**：改用 Python `zipfile`，以 `path.relative_to(root).as_posix()` 写入标准路径，ZIP 根目录直接包含 `Dockerfile` 和 `src/`。
   - **结果**：重新生成的 ZIP 条目为 `Dockerfile`、`src/lab5/*.java`，共 7 个文件，路径格式符合平台要求，成功提交并完成评测。
