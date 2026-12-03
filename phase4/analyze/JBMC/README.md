# JBMC 形式化验证前置配置

## 1. 为什么需要单独建模

本项目后端是 Spring Boot 应用，包含 MySQL、Redis、HTTP、record、依赖注入等。JBMC 直接分析整个 Spring 应用不可行，主要限制是：

- Spring 容器、反射、动态代理难以建模；
- 数据库、Redis、网络属于外部环境；
- Java 17 record/sealed 等特性支持有限；
- 全项目路径爆炸，无法在实验时间内完成。

因此采用“**抽取纯规则模型 + 编写 harness**”的方式：

```text
phase3/code/backend/.../DomainRules.java
        ↓ 手工同步
phase4/analyze/JBMC/model/formal/FormalDomainRules.java
        ↓ 调用
phase4/analyze/JBMC/harness/formal/DomainRulesHarness.java
        ↓
JBMC 有界模型检验
```

验证对象是抽取出来的模型，不是完整生产系统。报告中必须说明这个边界，不能把“模型验证通过”说成“整个系统已验证”。

另外，JBMC 6.11 自带 core-models 对 `Math.addExact` 的建模存在异常行为（例如把 `1 + 900000` 算成 `-4`），因此 `FormalDomainRules` 使用语义等价的显式溢出检查 `addExact`/`subtractExact`，避免把工具模型缺陷误判为业务缺陷。这一替代必须在报告中说明。

## 2. 前置条件

| 依赖 | 要求 | 检查方式 |
| --- | --- | --- |
| JDK | 17 | `D:\javajdk17\bin\javac.exe -version` |
| JBMC | CBMC 6.11.0 或更高 | `jbmc --version` |
| core-models.jar | JBMC 发行包自带 | 脚本自动查找或设置 `JBMC_CORE_MODELS` |

### Windows 安装

从 CBMC 官方 release 下载：

```text
https://github.com/diffblue/cbmc/releases
```

选择 `cbmc-6.11.0-win64.msi`，安装后把：

```text
C:\Program Files\cbmc\bin
```

加入 `PATH`，然后确认：

```powershell
jbmc --version
```

如果不想安装到系统目录，也可以把发行包解压到：

```text
phase4/analyze/JBMC/tools/cbmc/
```

可以运行仓库内的辅助脚本下载并解压：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\JBMC\install-jbmc.ps1
```

脚本会校验 MSI 的 SHA256，然后用 `msiexec /a` 解压到 `tools\cbmc`，不需要管理员权限。

`run.ps1` 会尝试查找：

```text
phase4/analyze/JBMC/tools/cbmc/bin/jbmc.exe
```

### Docker 方式

如果本机 Docker 可用：

```powershell
docker run --rm -v ${PWD}:/work -w /work ghcr.io/diffblue/cbmc:6.11.0 jbmc ...
```

### WSL / Ubuntu 方式

在 WSL 中安装 CBMC 的 `.deb` 包后，把 `jbmc` 路径传给脚本：

```powershell
.\run.ps1 -Jbmc "\\wsl$\Ubuntu\usr\bin\jbmc"
```

## 3. 运行

在仓库根目录：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\JBMC\run.ps1
```

如果 `jbmc` 不在 `PATH`：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\JBMC\run.ps1 `
  -Jbmc "C:\Program Files\cbmc\bin\jbmc.exe" `
  -CoreModels "C:\Program Files\cbmc\jbmc\core-models.jar"
```

脚本会：

1. 用 JDK 17 以 `--release 8` 编译模型和 harness（提高 JBMC 字节码兼容性）；
2. 逐个入口运行 JBMC；
3. 把每个入口的输出保存到 `raw/<方法名>.txt`；
4. 生成 `raw/summary.txt`。

## 4. 验证的性质

| Harness 方法 | 验证内容 |
| --- | --- |
| `checkPayDeadline` | 支付截止时间位于 `[accepted, close]` |
| `checkPromotionDeadline` | 候补确认截止时间位于 `[offered, close]` |
| `checkOverlapsSymmetric` | 区间重叠关系对称 |
| `checkCheckinClose` | 正常范围内验票关闭时刻位于 `[start, end]` |
| `checkCheckinWindow` | 开始前 2 小时开放、关闭边界为半开区间 |
| `checkPayDeadlineOverflow` | 极端 `accepted` 下 `Math.addExact` 不静默回绕 |
| `checkPromotionDeadlineOverflow` | 极端 `offered` 下 `Math.addExact` 不静默回绕 |
| `checkCheckinOpenOverflow` | 极端 `start` 下 `Math.subtractExact` 不静默回绕 |

其中 `*Overflow` 入口预期可能返回 `VERIFICATION FAILED`，因为原实现使用 `Math.addExact`/`Math.subtractExact`，在极端输入下会抛异常。这个结果要作为“潜在缺陷/模型边界”记录，不能直接算成正常业务缺陷；是否修复取决于输入范围是否可达。

## 5. 结果记录

本次实际运行结果见 `results.md`。

JBMC 输出保存到：

```text
phase4/analyze/JBMC/raw/
```

每个入口一个 `.txt` 文件，`summary.txt` 是汇总。报告中应记录：

- JBMC 版本、core-models 路径；
- 每个入口的 `VERIFICATION SUCCESSFUL` / `VERIFICATION FAILED`；
- 失败时的反例输入；
- 该反例在生产代码中是否可达；
- 模型与真实 `DomainRules` 的差异。

## 6. 结果解读

- `checkPayDeadline`、`checkPromotionDeadline`、`checkOverlapsSymmetric`、`checkCheckinClose`、`checkCheckinWindow` 预期在正常输入范围内为 `VERIFICATION SUCCESSFUL`。
- `checkPayDeadlineOverflow`、`checkPromotionDeadlineOverflow`、`checkCheckinOpenOverflow` 用来暴露极端输入下的 `ArithmeticException`，预期可能是 `VERIFICATION FAILED`；这不等于业务一定出错，要判断输入是否可达。
- 如果所有入口都出现奇怪的失败，先检查 `core-models.jar` 是否加载成功。缺少核心模型时，`Math.addExact` 等可能被 stub，结果是假反例。

## 7. 常见问题

### 找不到 jbmc

把 `C:\Program Files\cbmc\bin` 加入 `PATH`，或使用 `-Jbmc` 参数。

### 找不到 core-models.jar

使用 `-CoreModels` 参数指定。通常在 CBMC 安装目录的 `jbmc` 子目录下。

**不要在没有 core-models.jar 的情况下运行。** 缺少 Java 核心模型时，`Math.addExact`、`String` 等会被当作 stub，可能产生假反例，结果不能用于报告。

### JBMC 不支持 record / Spring

这是预期的。不要直接分析后端 JAR；只分析 `FormalDomainRules` 这类纯模型。

### 验证通过是否等于系统正确

不等于。JBMC 验证的是抽取模型，且循环/递归受 `--unwind` 限制。报告必须说明模型边界和未覆盖部分。
