package formal;

/**
 * JBMC 入口集合。
 *
 * <p>每个 public static 方法都可以作为 --function 的入口。参数由 JBMC 视为任意输入，方法内的 assert 是待验证性质。
 * 先验证正常输入范围，再单独验证极端值溢出，避免把“业务上不会出现的输入”混进正常性质。
 */
public final class DomainRulesHarness {
  private DomainRulesHarness() {}

  /** 支付截止时间应落在 [accepted, close]，且不因正常范围加法溢出。 */
  public static void checkPayDeadline(long accepted, long close) {
    if (accepted > close) return;
    if (accepted < Long.MIN_VALUE + 15 * 60_000L) return;
    if (accepted > Long.MAX_VALUE - 15 * 60_000L) return;
    long deadline = FormalDomainRules.payDeadline(accepted, close);
    assert deadline >= accepted : "deadline earlier than accepted";
    assert deadline <= close : "deadline later than close";
  }

  /** 极端 accepted 下，Math.addExact 应暴露溢出，而不是静默给出错误时间。 */
  public static void checkPayDeadlineOverflow(long accepted, long close) {
    if (accepted <= Long.MAX_VALUE - 15 * 60_000L) return;
    if (accepted > close) return;
    FormalDomainRules.payDeadline(accepted, close);
    assert false : "expected ArithmeticException for accepted near Long.MAX_VALUE";
  }

  /** 候补确认截止时间应落在 [offered, close]。 */
  public static void checkPromotionDeadline(long offered, long close) {
    if (offered > close) return;
    if (offered < Long.MIN_VALUE + 12 * 3_600_000L) return;
    if (offered > Long.MAX_VALUE - 12 * 3_600_000L) return;
    long deadline = FormalDomainRules.promotionDeadline(offered, close);
    assert deadline >= offered : "deadline earlier than offered";
    assert deadline <= close : "deadline later than close";
  }

  /** 极端 offered 下，Math.addExact 不应静默回绕。 */
  public static void checkPromotionDeadlineOverflow(long offered, long close) {
    if (offered <= Long.MAX_VALUE - 12 * 3_600_000L) return;
    if (offered > close) return;
    FormalDomainRules.promotionDeadline(offered, close);
    assert false : "expected ArithmeticException for offered near Long.MAX_VALUE";
  }

  /** 区间重叠关系应对称。 */
  public static void checkOverlapsSymmetric(long a, long b, long c, long d) {
    assert FormalDomainRules.overlaps(a, b, c, d)
            == FormalDomainRules.overlaps(c, d, a, b)
        : "overlaps must be symmetric";
  }

  /** 正常时间范围内，验票关闭时刻应落在 [start, end]。 */
  public static void checkCheckinClose(long start, long end) {
    if (start < 0) return;
    if (end < start) return;
    if (end > 1_000_000_000_000L) return;
    long close = FormalDomainRules.checkinClose(start, end);
    assert close >= start : "checkin close earlier than start";
    assert close <= end : "checkin close later than end";
  }

  /** 正常时间范围内，验票窗口的开启边界、关闭边界和半开区间语义。 */
  public static void checkCheckinWindow(long start, long end) {
    if (start < 7_200_001L) return;
    if (end < start) return;
    if (end > 1_000_000_000_000L) return;
    long open = start - 7_200_000L;
    long close = FormalDomainRules.checkinClose(start, end);
    assert FormalDomainRules.checkinWindow(open, start, end) : "window should open at start-2h";
    assert !FormalDomainRules.checkinWindow(open - 1, start, end)
        : "window must not open before start-2h";
    assert !FormalDomainRules.checkinWindow(close, start, end)
        : "window must be half-open at close";
  }

  /** 极端 start 下，checkinOpen 的 subtractExact 不应静默回绕。 */
  public static void checkCheckinOpenOverflow(long start) {
    if (start > Long.MIN_VALUE + 7_200_000L) return;
    FormalDomainRules.checkinOpen(start);
    assert false : "expected ArithmeticException for start near Long.MIN_VALUE";
  }
}
