package com.campus.ticketing.exp4;

import static org.assertj.core.api.Assertions.assertThat;

import com.campus.ticketing.service.core.DomainRules;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 实验四模糊测试：CSV 转义。
 *
 * <p>目标方法不连接数据库、不启动 Spring。模糊测试主要观察未捕获异常和输出不变量：
 * 返回值必须整体被双引号包裹。
 */
class CsvFuzzTest {
  @ValueSource(
      strings = {
        "plain",
        "a,b",
        "a\"b",
        "a\nb",
        "=SUM(A1)",
        "+cmd",
        "-1",
        "@user",
        "\tleading-tab",
        "\rleading-cr"
      })
  @FuzzTest(maxDuration = "30s")
  void csvAlwaysReturnsQuotedField(String value) {
    String result = DomainRules.csv(value);
    assertThat(result).startsWith("\"").endsWith("\"");
  }
}
