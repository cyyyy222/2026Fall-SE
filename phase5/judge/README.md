# 实验五 · 离线公开评测器

解压整个 ZIP，打开终端并进入解压目录。使用 Python 3.11 或更高版本，仅用标准库，无需 pip、平台账号或互联网。Windows 可将命令开头的 `python` 换为 `py -3`，macOS 和 Linux 可用 `python3`。

## 推荐方式 · 已有 Docker 镜像

在自己的代码目录构建 Linux 镜像。请提前准备好基础镜像与所有离线依赖。若已有本地镜像，可跳过构建步骤。

```sh
docker build --network=none --pull=false -t lab5:local .
```

回到解压目录，运行下面的命令。将 `lab5:local` 换成本机已有的镜像名。请使用本机 Docker 引擎，且只测试自己信任的镜像。

```sh
python lab5.py --image lab5:local
```

工具不会拉取镜像或上传代码。应用应按镜像默认入口监听 `0.0.0.0:8080`，数据保存在 `/data` 或声明的 VOLUME 下。工具将端口随机映射到 127.0.0.1，生成初始化令牌和专用空卷，启动容器后从就绪响应识别项目。P5 删除并重建测试容器，复用原卷核对账号、记录和初始化状态。结束时只清理本次创建的容器与卷，保留本机镜像。

- 学生容器整体使用 512 MiB、0.75 核和 128 个进程的限制。卷可写，没有附加目录容量限制。工具使用本机 Docker 默认网络，工具本身只连接回环地址，应用能否联网取决于你的 Docker 环境。
- 初始化卷根目录时默认使用被测镜像中的 `/bin/chmod`。精简镜像没有该命令时，请指定本机已有的辅助镜像，例如 `python lab5.py --image lab5:local --helper-image debian:trixie-slim`。
- 若启动失败，请确认 Docker 已启动、镜像名正确、容器主进程未退出、端口为 8080。异常断电或强制结束后，可用 `docker ps -a --filter label=course.lab5.offline` 和 `docker volume ls --filter label=course.lab5.offline` 查看本工具的临时资源。

## 另一种方式 · 连接本机服务

**只使用可丢弃的空测试库。** 评测会初始化、注册账号、修改权限和读写记录。首次就绪响应必须为 `initialized:false`。若已初始化，工具停止，不会重置数据库。此模式由你管理应用和测试数据。

在启动服务前，生成测试专用的 43 字符初始化令牌，并将同一令牌提供给本机服务和自测工具。请勿使用真实凭据或把令牌打包。以下命令在当前终端设置环境变量。

PowerShell

```powershell
$env:COURSE_BOOTSTRAP_TOKEN = python -c "import secrets; print(secrets.token_urlsafe(32))"
```

Bash / zsh

```sh
export COURSE_BOOTSTRAP_TOKEN="$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')"
```

从这个环境启动测试服务。如果手动启动容器，请传入 `-e COURSE_BOOTSTRAP_TOKEN`。启动后，在同一环境运行评测器。也可以在另一终端按提示输入相同令牌。

```sh
python lab5.py --port 8080
```

到 P5 时，保持评测器运行，在另一终端重建服务，复用原数据卷、令牌和端口。完成后输入 `YES`。工具会重新登录和核对数据，手动模式的容器重建动作由你确认。只查前 5 组时，可加 `--skip-restart`，P5 显示 SKIP。

## 看结果

默认生成 `lab5-report.html`，用浏览器离线打开并展开组名，查看路径、预期状态、实际状态、错误码和耗时。重复运行会更新同名报告。以下命令另存 HTML 和 JSON。

```sh
python lab5.py --image lab5:local --report result.html --json result.json
```

| 范围 | 检查内容 |
| --- | --- |
| SET | 空库就绪、初始化、确认就绪、首次登录与身份 |
| P0 | 管理员输错一次密码，再用正确密码登录 |
| P1 | 注册普通账号，登录、查看身份并登出 |
| P2 | 查看账号列表，授予管理员角色并重新登录 |
| P3 | 新增 990 分和 350 分两条记录，查看列表和详情 |
| P4 | 将第一条改为 1200 分，删除第二条，再查看列表 |
| P5 | 同卷重建，管理员重新登录并核对剩余记录 |

公开练习共 6 组。只有 P0 的错密登录预期返回 401，其他步骤均演示成功请求。正式评测仍按实验手册和 API 契约检查异常处理。

认证与线上公开练习一致。评测器发送规定的 Bearer 令牌，并在当前阶段按域名、路径和有效期回传服务设置的 Cookie。Cookie 只保存在内存中。进入 P5 时会清空旧会话并重新登录。

响应必须完整。若服务声明了 `Content-Length`，请按实际发送的字节数计算。即使已收到的 JSON 能解析，提前断开导致正文不足也会记为 REVIEW，依赖该步骤的后续样例会被阻塞。使用分块传输时，请确保完整发送结束块。

PASS 表示通过，FAIL 表示结果与约定不符，BLOCKED 表示前置步骤未通过，REVIEW 表示请求中断或结果需核对，SKIP 表示跳过。脚本退出码 0 表示全部通过，1 表示检查未通过，2 表示命令或运行环境错误，3 表示仅跳过 P5。

`lab5.yaml` 是公共 API v0.1 契约。随包的 `images.json` 列出评测机提供的 linux/amd64 基础镜像及清单摘要，本包不含镜像文件。自测只运行公开样例，不代替线上 ZIP 构建、正式评测和实验报告。
