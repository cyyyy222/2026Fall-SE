package formal;

/**
 * 从后端 DomainRules 抽取的纯规则模型，供 JBMC 做有界模型检验。
 *
 * <p>只保留 long/boolean 运算，避免 Spring、数据库、record、BigDecimal 等 JBMC 难以建模的依赖。
 * 方法逻辑必须与 phase3/code/backend/.../service/core/DomainRules.java 保持一致；修改时要同步。
 */
public final class FormalDomainRules {
  private FormalDomainRules() {}

  public static boolean overlaps(long a, long b, long c, long d) {
    return a < d && c < b;
  }

  public static long payDeadline(long accepted, long close) {
    return Math.min(addExact(accepted, 15 * 60_000L), close);
  }

  public static long promotionDeadline(long offered, long close) {
    return Math.min(addExact(offered, 12 * 3_600_000L), close);
  }

  public static long checkinOpen(long start) {
    return subtractExact(start, 2 * 3_600_000L);
  }

  /**
   * 与 Math.addExact 语义等价的溢出检查。
   *
   * <p>JBMC 6.11 自带 core-models 对 Math.addExact 的建模存在异常行为（1 + 900000 被算成 -4），
   * 因此模型改用这个显式检查，避免把工具模型缺陷当成业务缺陷。正式报告中应说明这一差异。
   */
  static long addExact(long left, long right) {
    long result = left + right;
    if (right > 0 && result < left) throw new ArithmeticException("long overflow");
    if (right < 0 && result > left) throw new ArithmeticException("long overflow");
    return result;
  }

  /** 与 Math.subtractExact 语义等价的溢出检查。 */
  static long subtractExact(long left, long right) {
    long result = left - right;
    if (right < 0 && result < left) throw new ArithmeticException("long overflow");
    if (right > 0 && result > left) throw new ArithmeticException("long overflow");
    return result;
  }

  public static long checkinClose(long start, long end) {
    return start + Math.max(0, end - start) / 2;
  }

  public static boolean checkinWindow(long now, long start, long end) {
    return now >= checkinOpen(start) && now < checkinClose(start, end);
  }
}
