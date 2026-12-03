# 实验四软件分析基线

本文件记录实验四“软件分析”部分固定的代码基线，保证静态分析、大模型分析和形式化验证针对同一份代码。

## 基线信息

| 项目 | 值 |
| --- | --- |
| 标签 | `exp4-analysis-baseline` |
| 标签对象 SHA | `5d7d3da8d83be5751a4cf8433acb8f80d646ac0d` |
| 对应 commit SHA | `c9de2c9f4cc9b44e06dfab6e65bc293b933bcd7a` |
| 创建日期 | 2026-12-03 |
| 创建时分支 | `main` |
| 用途 | 实验四软件分析的代码快照 |

说明：`exp4-analysis-baseline` 是 annotated tag，指向 commit `c9de2c9`。查看对应 commit：

```powershell
git rev-parse exp4-analysis-baseline^{commit}
```

## 分析范围

默认分析以下代码：

```text
phase3/code/backend/src/**
phase3/code/backend/pom.xml
phase3/code/frontend/src/**
phase3/code/frontend/package.json
phase3/code/frontend/package-lock.json
phase3/code/frontend/tsconfig.json
phase3/code/frontend/vite.config.ts
phase3/code/backend/requests/**        # 如使用 Bandit 分析 Python 联调脚本
```

以下内容不参与分析：

```text
phase1/、phase2/                        # 历史实验材料
phase4/ 中的手册和报告                  # 非被分析代码
phase3/code/backend/target/
phase3/code/frontend/dist/
phase3/code/frontend/node_modules/
phase3/code/backend/.m2/
backend-local.log*
build-*.log
application-local-private.yml
.env.local
```

注意：当前基线 commit 中已经跟踪了 `phase3/code/backend/backend-local.log.2026-11-04.0.gz`，它不会被分析工具扫描；后续提交不应再纳入日志文件。

## 工具与版本

分析时填写实际使用的版本，避免只固定 commit 而无法复现结果。

| 工具 | 版本 | 用途 |
| --- | --- | --- |
| JDK | 17 | Java 编译与运行 |
| Maven | 3.9.4 | 后端构建 |
| SpotBugs | 待记录 | Java 静态分析 |
| FindSecBugs | 待记录 | SpotBugs 安全规则插件 |
| 大模型 | 待记录 | 业务逻辑与安全审查 |
| JBMC | 待记录 | 纯规则形式化验证 |
| Node.js | >= 22.12 | 前端构建与检查 |

## 使用方法

只读分析时切换到基线：

```powershell
git switch --detach exp4-analysis-baseline
```

需要在基线上补分析脚本时，新建分支：

```powershell
git switch -c exp4-analysis exp4-analysis-baseline
```

比较基线与后续修改：

```powershell
git diff exp4-analysis-baseline^{commit}..HEAD -- phase3/code
```

## v2 分析基线

在 v1 代码快照之后，新增了以下分析工作并建立 `exp4-analysis-baseline-v2`：

- `phase4/analysis-fixtures`：12 类主动植入缺陷及检测结果；
- SpotBugs `analysis` profile 与原始报告；
- LLM 审查 prompt、原始输出、TP/FP 记录；
- JBMC 模型、harness、安装/运行脚本和验证结果；
- 三种工具的 TP/FP 对比与能力分析；
- `phase4/test/TESTING-PLAN.md` 软件测试规划。

v1 的代码 commit `c9de2c9` 保持不变；v2 只增加分析与测试规划材料，不修改业务源码，也不进行缺陷修复。

## 维护规则

1. 分析期间不要修改被分析的源码；三种工具必须使用同一基线。
2. 不要使用 `git commit --amend`、`git rebase` 或 `git tag -f` 改写/移动该基线。
3. 如果新增 SpotBugs 配置、植入缺陷模块或其他会被工具扫描的代码，先提交，再创建新标签（例如 `exp4-analysis-baseline-v2`），并让三种工具统一改用新标签。
4. 最终修复完成后另建 `exp4-final` 标签，通过 `git diff exp4-analysis-baseline^{commit}..exp4-final` 展示修复范围。
