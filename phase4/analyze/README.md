# 实验四分析产物

```text
phase4/
├─ analysis-fixtures/          主动植入缺陷模块
│  ├─ src/main/java/fixtures/PlantedDefects.java
│  └─ README.md
└─ analyze/
   ├─ BASELINE.md              分析基线说明
   ├─ comparison.md            三种工具 TP/FP 与能力对比
   ├─ LLM/                     大模型分析记录
   │  ├─ README.md
   │  ├─ prompts/backend-review.md
   │  ├─ raw/backend-review.md
   │  ├─ true_positive.json
   │  └─ false_positive.json
   ├─ SpotBugs/                真实后端代码静态分析
   │  ├─ README.md
   │  ├─ run.ps1
   │  ├─ run-fixtures.ps1
   │  ├─ real-scan-summary.md
   │  ├─ fixture-results.md
   │  ├─ fixture-results.json
   │  ├─ raw/
   │  ├─ raw-fixtures/
   │  ├─ true_positive.json
   │  └─ false_positive.json
   └─ JBMC/                    形式化验证模型与前置配置
      ├─ README.md
      ├─ install-jbmc.ps1
      ├─ run.ps1
      ├─ model/formal/FormalDomainRules.java
      ├─ harness/formal/DomainRulesHarness.java
      ├─ results.md
      └─ raw/
```

## 运行顺序

1. 扫描后端真实代码：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\SpotBugs\run.ps1
```

2. 扫描主动植入缺陷：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\SpotBugs\run-fixtures.ps1
```

3. 运行 JBMC 形式化验证：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\analyze\JBMC\run.ps1
```

## 相关文档

- 软件测试规划：`phase4/test/TESTING-PLAN.md`

## 记录原则

- `true_positive.json` 只放确认存在的缺陷；
- `false_positive.json` 只放确认误报；
- 每条记录必须有文件、行号、代码片段和判定依据；
- 原始报告保留在 `raw/` 和 `raw-fixtures/`，不能只保留人工筛选后的结果；
- 植入缺陷的检测结果与真实项目扫描结果分开统计；
- JBMC 验证的是抽取模型，不能宣称已验证完整 Spring 系统。
