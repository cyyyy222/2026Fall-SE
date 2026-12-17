# 实验五本地测试命令文档（PowerShell）

本文件提供实验手册要求的三组自测场景，以及重启持久化补充测试的完整命令。所有命令都可以复制到终端中执行。

## 0. 在哪个终端操作

在 Windows 上打开 **Windows Terminal**（或“终端”应用），点击标签栏的 `+` 旁下拉箭头，选择 **Windows PowerShell** 或 **PowerShell**。建议开两个 PowerShell 标签页/窗口：

- **终端 A**：编译并启动 Java 服务，保持窗口不关闭
- **终端 B**：执行接口请求并截图

> 不要使用 `cmd.exe`、Git Bash 或 Python 交互窗口执行本文命令，这些是 PowerShell 语法。  
> 如果你的电脑同时运行着 phase3 后端占用了 8080 端口，可先执行：
> ```powershell
> Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
> ```
> 若 8080 已被占用，请把下文所有 `8080` 改为 `18080`（终端 A 的 `$env:PORT` 和终端 B 的 `$ApiBase` 都要改）。

---

## 1. 终端 A：编译并启动服务

在终端 A 中**按顺序**执行：

```powershell
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8

# 准备本地测试目录（首次启动或需要重置空库时执行）
$base = Join-Path $env:TEMP 'lab5-java-local'
if (Test-Path $base) { Remove-Item -Recurse -Force $base }
New-Item -ItemType Directory -Force -Path "$base\classes", "$base\data" | Out-Null

# 编译源码到临时目录
$files = Get-ChildItem -Recurse 'D:\2026Fall-SE\phase5\code\src' -Filter *.java | ForEach-Object { $_.FullName }
& 'D:\javajdk17\bin\javac.exe' -encoding UTF-8 -Xlint:all -d "$base\classes" @files
if ($LASTEXITCODE -ne 0) { Write-Host '编译失败' -ForegroundColor Red }

# 设置本地测试环境变量并启动
$env:COURSE_BOOTSTRAP_TOKEN = 'lab5-local-test-token-only-do-not-use-online'
$env:DATA_DIR = "$base\data"
$env:PORT = '8080'
& 'D:\javajdk17\bin\java.exe' -Xms16m -Xmx128m -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -XX:ActiveProcessorCount=1 -XX:+UseSerialGC -Xss256k -cp "$base\classes" lab5.Main
```

看到下面这行说明服务启动成功，终端 A 保持打开：

```text
listening on 0.0.0.0:8080 (project=events)
```

> 本地测试使用的初始化令牌 `lab5-local-test-token-only-do-not-use-online` 是公开的假令牌，**仅用于本地**，不要用于线上；截图时请打码。

---

## 2. 终端 B：准备请求工具和变量

新开一个 PowerShell 窗口/标签页作为终端 B，**完整复制下面整段**执行：

```powershell
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8

$ApiBase = 'http://127.0.0.1:8080'
$BootstrapToken = 'lab5-local-test-token-only-do-not-use-online'

Add-Type -AssemblyName System.Net.Http
$handler = New-Object System.Net.Http.HttpClientHandler
$handler.UseProxy = $false
$script:Http = [System.Net.Http.HttpClient]::new($handler)
$script:Http.Timeout = [TimeSpan]::FromSeconds(15)

function Call-Api {
    param(
        [Parameter(Mandatory = $true)][string]$Method,
        [Parameter(Mandatory = $true)][string]$Path,
        [string]$Token = '',
        [object]$Json = $null,
        [string]$ContentType = 'application/json'
    )
    $request = [System.Net.Http.HttpRequestMessage]::new(
        [System.Net.Http.HttpMethod]::new($Method),
        ($ApiBase + $Path)
    )
    if ($Token) {
        $request.Headers.Authorization = [System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token)
    }
    if ($null -ne $Json) {
        $request.Content = [System.Net.Http.StringContent]::new(
            [string]$Json,
            [System.Text.Encoding]::UTF8,
            $ContentType
        )
    }
    $response = $script:Http.SendAsync($request).GetAwaiter().GetResult()
    $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()

    Write-Host ("HTTP {0} {1}  {2} {3}" -f [int]$response.StatusCode, $response.ReasonPhrase, $Method, $Path) -ForegroundColor Cyan
    $www = $response.Headers.WwwAuthenticate | ForEach-Object { $_.ToString() }
    if ($www) {
        Write-Host ("WWW-Authenticate: " + ($www -join ', ')) -ForegroundColor Yellow
    }
    if ($body) {
        try {
            Write-Host (($body | ConvertFrom-Json) | ConvertTo-Json -Depth 10)
        } catch {
            Write-Host $body
        }
    } else {
        Write-Host '(empty body)'
    }
    return $body
}

Write-Host '请求工具已就绪'
```

之后所有 `Call-Api ...` 命令都在**终端 B**执行，不需要重新定义这个函数。

> 每个 `Call-Api` 会先打印 `HTTP 状态码`，再打印格式化 JSON 或 `(empty body)`，可以直接截图。  
> 截图前请用截图工具/马赛克遮住 `accessToken`、`Authorization` 中的令牌以及命令里的密码。

---

## 3. 场景一：空库初始化与登录

在终端 B 按顺序执行（建议每条或每组后截图）：

### 3.1 初始化前检查就绪：预期 200、`initialized:false`

```powershell
Call-Api -Method GET -Path '/v1/ready'
```

### 3.2 空库时合法登录：预期 401 `INVALID_CREDENTIALS`

```powershell
Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"course_admin","password":"Course#2027"}'
```

### 3.3 初始化前普通注册：预期 409 `NOT_INITIALIZED`

```powershell
Call-Api -Method POST -Path '/v1/accounts' -Json '{"username":"trial_buyer","password":"Course#2027"}'
```

### 3.4 不带初始化令牌调用 bootstrap：预期 401 `UNAUTHENTICATED`，带 `WWW-Authenticate: Bearer`

```powershell
Call-Api -Method POST -Path '/v1/bootstrap' -Json '{"username":"course_admin","password":"Course#2027"}'
```

### 3.5 用初始化令牌创建管理员：预期 201

```powershell
$bootstrapBody = Call-Api -Method POST -Path '/v1/bootstrap' -Token $BootstrapToken -Json '{"username":"course_admin","password":"Course#2027"}'
$admin = $bootstrapBody | ConvertFrom-Json
$admin | ConvertTo-Json -Depth 10
```

预期返回类似：

```json
{
  "id": "acc_00000001",
  "username": "course_admin",
  "displayName": "课程业务管理员",
  "role": "admin",
  "status": "active"
}
```

### 3.6 初始化后再查就绪：预期 200、`initialized:true`

```powershell
Call-Api -Method GET -Path '/v1/ready'
```

### 3.7 管理员登录：预期 200

```powershell
$loginBody = Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"course_admin","password":"Course#2027"}'
$login = $loginBody | ConvertFrom-Json
$adminToken = $login.accessToken
$login.user | ConvertTo-Json -Depth 10
```

### 3.8 查询当前身份：预期 200，和初始化响应、登录 `user` 逐项一致

```powershell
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

这三组字段应完全一致（`acc_00000001`、`course_admin`、`课程业务管理员`、`admin`、`active`）。

---

## 4. 场景二：普通账号与权限

在终端 B 按顺序执行：

### 4.1 注册普通账号：预期 201，`role=participant`，`displayName` 等于用户名

```powershell
$regBody = Call-Api -Method POST -Path '/v1/accounts' -Json '{"username":"trial_buyer","password":"Course#2027"}'
$buyer = $regBody | ConvertFrom-Json
$buyer | ConvertTo-Json -Depth 10
```

### 4.2 重复注册同一用户名：预期 409 `USERNAME_TAKEN`

```powershell
Call-Api -Method POST -Path '/v1/accounts' -Json '{"username":"trial_buyer","password":"Other#2027"}'
```

### 4.3 普通账号登录两次：预期均为 200，且两个令牌不同

```powershell
$buyerLoginA = Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"trial_buyer","password":"Course#2027"}'
$buyerA = $buyerLoginA | ConvertFrom-Json
$buyerLoginB = Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"trial_buyer","password":"Course#2027"}'
$buyerB = $buyerLoginB | ConvertFrom-Json
$buyerToken = $buyerB.accessToken
Write-Host ("两个令牌不同: " + ($buyerA.accessToken -ne $buyerB.accessToken))
```

### 4.4 普通账号访问账号列表：预期 403 `FORBIDDEN`

```powershell
Call-Api -Method GET -Path '/v1/accounts' -Token $buyerA.accessToken
```

### 4.5 管理员访问账号列表：预期 200，包含管理员和普通账号，ID 升序

```powershell
Call-Api -Method GET -Path '/v1/accounts' -Token $adminToken
```

### 4.6 登出普通账号 A：预期 204 空正文；A 令牌失效返回 401；B 令牌仍有效返回 200

```powershell
Call-Api -Method POST -Path '/v1/auth/logout' -Token $buyerA.accessToken
Call-Api -Method GET -Path '/v1/me' -Token $buyerA.accessToken
Call-Api -Method GET -Path '/v1/me' -Token $buyerB.accessToken
```

> 注意：后续业务记录测试使用 `$buyerToken`（即 B 的令牌，仍有效）。

---

## 5. 场景三：业务记录与权限

在终端 B 按顺序执行：

### 5.1 管理员新增两条记录：预期两次 201，得到两个不同 ID

```powershell
$item1Body = Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":990}'
$item1 = $item1Body | ConvertFrom-Json
$item2Body = Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":350}'
$item2 = $item2Body | ConvertFrom-Json

Write-Host ("第一条 ID: " + $item1.id)
Write-Host ("第二条 ID: " + $item2.id)
```

### 5.2 管理员查询列表和第一条详情：预期 200

```powershell
Call-Api -Method GET -Path '/v1/item' -Token $adminToken
Call-Api -Method GET -Path "/v1/item?id=$($item1.id)" -Token $adminToken
```

### 5.3 普通用户查询列表和详情：预期 200

```powershell
Call-Api -Method GET -Path '/v1/item' -Token $buyerToken
Call-Api -Method GET -Path "/v1/item?id=$($item1.id)" -Token $buyerToken
```

### 5.4 普通用户尝试新增、修改、删除：预期全部 403 `FORBIDDEN`

```powershell
Call-Api -Method POST -Path '/v1/item' -Token $buyerToken -Json '{"value":100}'
Call-Api -Method PATCH -Path "/v1/item?id=$($item1.id)" -Token $buyerToken -Json '{"value":100}'
Call-Api -Method DELETE -Path "/v1/item?id=$($item1.id)" -Token $buyerToken
```

### 5.5 管理员确认普通用户写入失败后数据未变：预期仍为 990 和 350

```powershell
Call-Api -Method GET -Path '/v1/item' -Token $adminToken
```

### 5.6 管理员提交非法业务记录：预期全部 422 `INVALID_REQUEST`

```powershell
Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{}'
Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":9.9}'
Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":1000001}'
Call-Api -Method POST -Path '/v1/item' -Token $adminToken -Json '{"value":990,"extra":1}'
```

### 5.7 管理员修改第一条为 1200 分：预期 200，随后详情和列表读回 1200

```powershell
Call-Api -Method PATCH -Path "/v1/item?id=$($item1.id)" -Token $adminToken -Json '{"value":1200}'
Call-Api -Method GET -Path "/v1/item?id=$($item1.id)" -Token $adminToken
Call-Api -Method GET -Path '/v1/item' -Token $adminToken
```

### 5.8 管理员删除第二条：预期 204 空正文；删除后再查返回 404；列表只剩第一条 1200

```powershell
Call-Api -Method DELETE -Path "/v1/item?id=$($item2.id)" -Token $adminToken
Call-Api -Method GET -Path "/v1/item?id=$($item2.id)" -Token $adminToken
Call-Api -Method PATCH -Path "/v1/item?id=$($item2.id)" -Token $adminToken -Json '{"value":100}'
Call-Api -Method GET -Path '/v1/item' -Token $adminToken
```

预期列表：

```json
{
  "items": [
    {
      "id": "I1",
      "value": 1200
    }
  ]
}
```

---

## 6. 补充场景：重启服务后数据仍在（对应同卷重建）

### 6.1 在终端 A 停止服务

在终端 A 窗口按 `Ctrl + C`，确认进程退出。

### 6.2 在终端 A 用同一个 `DATA_DIR` 重新启动

**不要删除 `$base`**，在终端 A 执行：

```powershell
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$base = Join-Path $env:TEMP 'lab5-java-local'
$env:COURSE_BOOTSTRAP_TOKEN = 'lab5-local-test-token-only-do-not-use-online'
$env:DATA_DIR = "$base\data"
$env:PORT = '8080'
& 'D:\javajdk17\bin\java.exe' -Xms16m -Xmx128m -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m -XX:ActiveProcessorCount=1 -XX:+UseSerialGC -Xss256k -cp "$base\classes" lab5.Main
```

看到 `listening on 0.0.0.0:8080 (project=events)` 后继续。

### 6.3 在终端 B 检查重启后的状态和记录

```powershell
# 预期 initialized:true
Call-Api -Method GET -Path '/v1/ready'

# 用原管理员凭据重新登录
$loginAgainBody = Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"course_admin","password":"Course#2027"}'
$loginAgain = $loginAgainBody | ConvertFrom-Json
$adminToken2 = $loginAgain.accessToken

# 预期列表只剩第一条 I1，金额 1200
Call-Api -Method GET -Path '/v1/item' -Token $adminToken2

# 预期已删除的第二条返回 404
Call-Api -Method GET -Path "/v1/item?id=$($item2.id)" -Token $adminToken2

# 普通账号 B 原令牌（未登出且未改权限）也仍可用
Call-Api -Method GET -Path '/v1/me' -Token $buyerToken
```

> 如果终端 B 关闭过，请先重新执行第 2 节的工具定义，并把变量名 `$adminToken2`、`$item2` 用实际值替换后再查。

---

## 7. 附加场景：修改角色/停用账号（可选，报告截图可用）

在终端 B 当前会话继续执行（`$buyer` 是前面注册得到的账号对象）：

### 7.1 管理员把普通账号改为 `admin`

```powershell
$promoteBody = Call-Api -Method PUT -Path "/v1/accounts/$($buyer.id)/access" -Token $adminToken -Json '{"role":"admin","status":"active"}'
$promoted = $promoteBody | ConvertFrom-Json
```

预期：200，返回 `role: "admin"`。普通账号旧令牌 `$buyerToken` 应立即失效：

```powershell
Call-Api -Method GET -Path '/v1/me' -Token $buyerToken
```

预期：401 `UNAUTHENTICATED`。重新登录后 `user.role` 为 `admin`：

```powershell
$buyerAdminLoginBody = Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"trial_buyer","password":"Course#2027"}'
$buyerAdmin = $buyerAdminLoginBody | ConvertFrom-Json
$buyerAdminToken = $buyerAdmin.accessToken
$buyerAdmin.user | ConvertTo-Json -Depth 10
```

### 7.2 相同角色和状态重复提交：预期 200，现有令牌继续有效

```powershell
Call-Api -Method PUT -Path "/v1/accounts/$($buyer.id)/access" -Token $adminToken -Json '{"role":"admin","status":"active"}'
Call-Api -Method GET -Path '/v1/me' -Token $buyerAdminToken
```

### 7.3 停用再启用该账号：停用时正确密码登录也返回 401，启用后可重新登录

```powershell
# 停用
Call-Api -Method PUT -Path "/v1/accounts/$($buyer.id)/access" -Token $adminToken -Json '{"role":"admin","status":"disabled"}'
# 停用后旧令牌 401
Call-Api -Method GET -Path '/v1/me' -Token $buyerAdminToken
# 停用后登录 401 INVALID_CREDENTIALS
Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"trial_buyer","password":"Course#2027"}'
# 重新启用
Call-Api -Method PUT -Path "/v1/accounts/$($buyer.id)/access" -Token $adminToken -Json '{"role":"admin","status":"active"}'
# 重新启用后旧令牌仍无效（401），重新登录可得到新令牌
Call-Api -Method GET -Path '/v1/me' -Token $buyerAdminToken
Call-Api -Method POST -Path '/v1/auth/login' -Json '{"username":"trial_buyer","password":"Course#2027"}'
```

### 7.4 禁止修改本人和初始管理员：预期 403 `FORBIDDEN`

```powershell
# 管理员修改自己（$admin 是初始管理员，同时满足两个条件）
Call-Api -Method PUT -Path "/v1/accounts/$($admin.id)/access" -Token $adminToken -Json '{"role":"admin","status":"active"}'
```

---

## 8. 可选：运行离线公开评测器（本机端口模式）

在终端 A 服务运行时，另开一个 PowerShell 或在终端 B 执行（不需要 Docker）：

```powershell
cd D:\2026Fall-SE\phase5\judge
$env:COURSE_BOOTSTRAP_TOKEN = 'lab5-local-test-token-only-do-not-use-online'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
python lab5.py --port 8080 --skip-restart --report "$env:TEMP\lab5-report.html" --json "$env:TEMP\lab5-result.json"
```

注意：评测器要求目标实例是**尚未初始化的空库**。如果前面已经手动初始化过账号库，请先停掉终端 A，清空并重建 `$base\data` 后再按第 1 节启动（或者换一个新的 `DATA_DIR` 和端口），再运行评测器。成功时终端会显示 SET、P0–P4 的 `PASS`，`P5 SKIP`（因 `--skip-restart`）；生成的 HTML 报告可用浏览器打开截图作为补充证据。

---

## 9. 截图清单与注意事项

需要提交/放进报告的截图至少覆盖：

1. 场景一：`/v1/ready` 初始化前后、bootstrap 201、login 200、`/v1/me` 200、三次账号字段一致
2. 场景二：注册 201、重复注册 409 `USERNAME_TAKEN`、普通账号读账号列表 403 `FORBIDDEN`、管理员列表 200、登出后令牌失效
3. 场景三：管理员新增 201（990/350）、普通用户查询 200、普通用户写入 403、管理员改 1200 和删除 204、删除后 404、列表内容
4. 可选补充：重启后 initialized:true 和数据读回（P5 证据）

**截图脱敏**：

- 遮住 `accessToken` 的全部值（只保留开头一两位即可）
- 遮住命令行里的密码和 `COURSE_BOOTSTRAP_TOKEN`
- 遮住 `state.json` 中的 `passwordHash`/`tokenHash`（如果展示文件内容）
- 不要截图包含完整真实凭据的私人文件
