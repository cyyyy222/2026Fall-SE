package fixtures;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Random;
import org.slf4j.Logger;

/**
 * 实验四主动植入缺陷样例。
 *
 * <p>本类只用于比较 SpotBugs/FindSecBugs 的检出能力，不进入生产代码，不会被 Spring 扫描或打包进后端 JAR。
 */
public final class PlantedDefects {

  /** 故意硬编码口令，预期触发 FindSecBugs HARD_CODE_PASSWORD。 */
  private static final String DB_PASSWORD = "root123";

  /** 故意不初始化，预期触发空指针类告警。 */
  private String uninitialized;

  /** 故意对确定为 null 的值解引用，预期触发 NP_ALWAYS_NULL。 */
  public int nullDereference() {
    String value = null;
    return value.length();
  }

  /** 故意读取未初始化字段，预期触发 NP_UNWRITTEN_FIELD/NP_NULL_ON_SOME_PATH。 */
  public int uninitializedFieldDereference() {
    return uninitialized.length();
  }

  /** 故意不关闭输入流，预期触发 OS_OPEN_STREAM。 */
  public int resourceLeak(Path path) throws IOException {
    InputStream input = Files.newInputStream(path);
    return input.read();
  }

  /** 故意重复关闭，Java 中通常不会崩溃，用于观察静态工具能否识别“重复释放”。 */
  public void doubleClose(Path path) throws IOException {
    InputStream input = Files.newInputStream(path);
    input.close();
    input.close();
  }

  /** 故意把客户端输入拼进文件路径，预期触发 FindSecBugs 路径穿越规则。 */
  public String pathTraversal(String fileName) throws IOException {
    File base = new File("/srv/ticketing/files");
    File target = new File(base, fileName);
    return Files.readString(target.toPath());
  }

  /** 故意拼接 SQL，预期触发 SQL_INJECTION_JDBC。 */
  public ResultSet sqlInjection(Connection connection, String username) throws SQLException {
    Statement statement = connection.createStatement();
    return statement.executeQuery(
        "SELECT id, username FROM users WHERE username='" + username + "'");
  }

  /** 故意拼接命令，预期触发 COMMAND_INJECTION。 */
  public Process commandInjection(String host) throws IOException {
    return Runtime.getRuntime().exec("ping -n 1 " + host);
  }

  /** 故意使用可预测随机数，预期触发 PREDICTABLE_RANDOM。 */
  public int weakRandomToken() {
    return new Random().nextInt(1_000_000);
  }

  /** 故意反序列化不可信输入，预期触发 OBJECT_DESERIALIZATION。 */
  public Object insecureDeserialization(InputStream input) throws IOException, ClassNotFoundException {
    try (ObjectInputStream stream = new ObjectInputStream(input)) {
      return stream.readObject();
    }
  }

  /** 故意在日志中直接拼接客户端输入，预期触发 CRLF_INJECTION_LOGS。 */
  public void logInjection(Logger log, String username) {
    log.info("login user=" + username);
  }

  /** 故意返回硬编码口令，预期触发 HARD_CODE_PASSWORD。 */
  public String hardcodedPassword() {
    return DB_PASSWORD;
  }

  /** 故意先检查后扣减，用于观察静态工具是否报告竞态条件。 */
  public boolean raceCondition() {
    if (stock > 0) {
      stock = stock - 1;
      return true;
    }
    return false;
  }

  private int stock = 1;
}
