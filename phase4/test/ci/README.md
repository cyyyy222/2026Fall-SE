# GitHub Actions CI 说明

## 工作流

文件：

```text
.github/workflows/ci.yml
```

名称：

```text
Campus Ticketing CI
```

触发条件：

- push 到 `main`
- 向 `main` 提交 Pull Request
- 手动 `workflow_dispatch`

## 执行的检查

| Job | 内容 |
| --- | --- |
| `Backend tests` | JDK 17 + `mvn -B test` |
| `Backend tests` | `mvn -B -Pexp4-unit -Dtest=DomainRulesBoundaryTest test` |
| `Frontend tests and build` | Node 22 + `npm ci`、`npm test`、`npm run build` |

不放入默认 CI 的内容：

- A 方式集成测试：需要真实 MySQL/Redis 和私有配置；
- Jazzer 模糊测试：运行时间较长，结果带随机性；
- SpotBugs：本次实验单独在本地运行，报告已保存在 `phase4/analyze/SpotBugs/`。

## 本地验证结果

已实际运行：

```text
后端默认测试：66 条通过
实验四单元测试：31 条通过
前端测试：22 条通过
前端构建：通过
```

## 推送与截图

1. 提交并推送 `.github/workflows/ci.yml`：

```powershell
git add .github/workflows/ci.yml
git commit -m "ci: add GitHub Actions workflow"
git push origin main
```

2. 打开 GitHub 仓库的 **Actions** 页面；
3. 选择 `Campus Ticketing CI`；
4. 等待 `Backend tests` 和 `Frontend tests and build` 都变绿；
5. 截图，要求包含：
   - 工作流名称；
   - 触发事件；
   - 两个 job；
   - 所有步骤绿色对勾。

建议保存为：

```text
phase4/test/ci/ci-success.png
```

当前还没有推送，也没有截图；需要由仓库所有者完成推送和截图。
