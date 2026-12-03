# 实验四模糊测试

## 目标

- 工具：Jazzer 0.30.0（`jazzer-junit`）
- 目标方法：`DomainRules.csv(String)`
- 原因：导出名单时使用 CSV 转义，涉及公式注入、引号、逗号、换行等边界；纯函数，不连接数据库。
- 测试类：`phase4/test/fuzz/java/com/campus/ticketing/exp4/CsvFuzzTest.java`

## 模糊测试做什么

Jazzer 会基于初始语料不断变异字符串，调用：

```java
DomainRules.csv(value)
```

测试断言：

```java
assertThat(result).startsWith("\"").endsWith("\"");
```

同时观察是否出现未捕获异常、OOM 或超时。

## 初始语料

测试使用 `@ValueSource` 提供：

- 普通文本；
- 含逗号；
- 含双引号；
- 含换行；
- 公式前缀 `= + - @`；
- 制表符、回车开头。

## 运行

```powershell
$env:JAVA_HOME='D:\javajdk17'
$env:JAZZER_FUZZ='1'
Set-Location D:\2026Fall-SE\phase3\code\backend
& 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd' -B `
  -Pexp4-fuzz `
  "-Dtest=CsvFuzzTest" test
```

或：

```powershell
powershell -ExecutionPolicy Bypass -File .\phase4\test\fuzz\run.ps1
```

`JAZZER_FUZZ=1` 必须设置，否则 JUnit 只做固定种子回归，不进入模糊测试模式。

## 结果

见 `results.md`。

## 说明

- Jazzer 自动生成的 `.cifuzz-corpus/` 已加入后端 `.gitignore`；
- 本次没有发现崩溃用例，`crashes/` 为空；
- 模糊测试不能证明“没有缺陷”，只代表本次运行时间和目标范围内未发现异常；
- 不修改业务代码，不进行缺陷修复。
