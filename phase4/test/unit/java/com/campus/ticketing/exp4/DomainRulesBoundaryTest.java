package com.campus.ticketing.exp4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campus.ticketing.common.ApiException;
import com.campus.ticketing.dto.requests.Requests;
import com.campus.ticketing.service.core.DomainRules;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * 实验四单元测试：领域规则边界。
 *
 * <p>覆盖区间、截止时间、验票窗口、比例、CSV 和活动草稿校验，使用判定/边界/路径组合。
 * 该测试只调用纯规则，不启动 Spring、不连接 MySQL/Redis。
 */
class DomainRulesBoundaryTest {
  private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-05T10:00:00+08:00");
  private static final long NOW_MS = NOW.toInstant().toEpochMilli();

  @Test
  void overlapsTreatsTouchingIntervalsAsNonOverlapping() {
    assertThat(DomainRules.overlaps(10, 20, 20, 30)).isFalse();
    assertThat(DomainRules.overlaps(10, 21, 20, 30)).isTrue();
    assertThat(DomainRules.overlaps(10, 30, 15, 20)).isTrue();
    assertThat(DomainRules.overlaps(10, 10, 10, 20)).isFalse();
  }

  @Test
  void payDeadlineUsesFifteenMinutesAndNeverExceedsClose() {
    assertThat(DomainRules.payDeadline(1_000, 1_000 + 15 * 60_000L))
        .isEqualTo(1_000 + 15 * 60_000L);
    assertThat(DomainRules.payDeadline(1_000, 1_000 + 15 * 60_000L - 1))
        .isEqualTo(1_000 + 15 * 60_000L - 1);
  }

  @Test
  void payDeadlineRejectsLongOverflow() {
    assertThatThrownBy(() -> DomainRules.payDeadline(Long.MAX_VALUE, Long.MAX_VALUE))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void promotionDeadlineUsesTwelveHoursAndNeverExceedsClose() {
    assertThat(DomainRules.promotionDeadline(1_000, 1_000 + 12 * 3_600_000L))
        .isEqualTo(1_000 + 12 * 3_600_000L);
    assertThat(DomainRules.promotionDeadline(1_000, 1_000 + 12 * 3_600_000L - 1))
        .isEqualTo(1_000 + 12 * 3_600_000L - 1);
  }

  @Test
  void promotionDeadlineRejectsLongOverflow() {
    assertThatThrownBy(() -> DomainRules.promotionDeadline(Long.MAX_VALUE, Long.MAX_VALUE))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void checkinOpenAndCloseUseDefinedWindow() {
    long start = 10 * 3_600_000L;
    long end = 12 * 3_600_000L;
    assertThat(DomainRules.checkinOpen(start)).isEqualTo(start - 2 * 3_600_000L);
    assertThat(DomainRules.checkinClose(start, end)).isEqualTo(start + 3_600_000L);
  }

  @Test
  void checkinCloseHandlesZeroAndNegativeDuration() {
    long start = 10 * 3_600_000L;
    assertThat(DomainRules.checkinClose(start, start)).isEqualTo(start);
    assertThat(DomainRules.checkinClose(start, start - 1)).isEqualTo(start);
  }

  @Test
  void checkinWindowIsHalfOpenAtOpenAndCloseBoundaries() {
    long start = 10 * 3_600_000L;
    long end = 12 * 3_600_000L;
    long open = start - 2 * 3_600_000L;
    long close = DomainRules.checkinClose(start, end);

    assertThat(DomainRules.checkinWindow(open - 1, start, end)).isFalse();
    assertThat(DomainRules.checkinWindow(open, start, end)).isTrue();
    assertThat(DomainRules.checkinWindow(close - 1, start, end)).isTrue();
    assertThat(DomainRules.checkinWindow(close, start, end)).isFalse();
  }

  @Test
  void checkinOpenRejectsLongUnderflow() {
    assertThatThrownBy(() -> DomainRules.checkinOpen(Long.MIN_VALUE))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void ratioHandlesZeroDenominatorRoundingAndNegativeValues() {
    assertThat(DomainRules.ratio(0, 0)).isZero();
    assertThat(DomainRules.ratio(1, 3)).isEqualTo(0.333333);
    assertThat(DomainRules.ratio(2, 3)).isEqualTo(0.666667);
    assertThat(DomainRules.ratio(-1, 3)).isEqualTo(-0.333333);
  }

  @Test
  void csvQuotesCommasQuotesNewlinesAndFormulaPrefixes() {
    assertThat(DomainRules.csv("plain")).isEqualTo("\"plain\"");
    assertThat(DomainRules.csv("a,b")).isEqualTo("\"a,b\"");
    assertThat(DomainRules.csv("a\"b")).isEqualTo("\"a\"\"b\"");
    assertThat(DomainRules.csv("a\nb")).isEqualTo("\"a\nb\"");
    assertThat(DomainRules.csv("=SUM(A1)")).isEqualTo("\"'=SUM(A1)\"");
    assertThat(DomainRules.csv("@cmd")).isEqualTo("\"'@cmd\"");
  }

  @Test
  void csvTreatsNullAsEmptyString() {
    assertThat(DomainRules.csv(null)).isEqualTo("\"\"");
  }

  @Test
  void completeDraftAcceptsValidSessionAndTicketType() {
    var session = session(UUID.randomUUID(), "第一场", 100, List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatCode(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .doesNotThrowAnyException();
  }

  @Test
  void incompleteDraftOnlyChecksIdsAndTimeRelationships() {
    var session = session(UUID.randomUUID(), "第一场", 100, List.of(type(UUID.randomUUID(), "普通票", 100)));
    var draft = new Requests.Draft(0L, null, null, null, List.of(session));
    assertThatCode(() -> DomainRules.draft(draft, false, NOW_MS)).doesNotThrowAnyException();
  }

  @Test
  void draftRejectsDuplicateSessionIds() {
    var session = session(UUID.randomUUID(), "第一场", 100, List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session, session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsDuplicateSessionNames() {
    var first = session(UUID.randomUUID(), "同名场次", 100, List.of(type(UUID.randomUUID(), "普通票", 100)));
    var second = session(UUID.randomUUID(), "同名场次", 100, List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(first, second)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsStartNotBeforeEnd() {
    var session =
        new Requests.SessionDraft(
            UUID.randomUUID(),
            "第一场",
            NOW.plusHours(10),
            NOW.plusHours(9),
            "教室",
            100,
            NOW.plusHours(1),
            NOW.plusHours(7),
            List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsSalesOpenNotBeforeRegistrationClose() {
    var session =
        new Requests.SessionDraft(
            UUID.randomUUID(),
            "第一场",
            NOW.plusHours(8),
            NOW.plusHours(10),
            "教室",
            100,
            NOW.plusHours(6),
            NOW.plusHours(5),
            List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsRegistrationCloseAfterStart() {
    var session =
        new Requests.SessionDraft(
            UUID.randomUUID(),
            "第一场",
            NOW.plusHours(8),
            NOW.plusHours(10),
            "教室",
            100,
            NOW.plusHours(1),
            NOW.plusHours(9),
            List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsTicketCapacitySumAboveSessionCapacity() {
    var session =
        session(
            UUID.randomUUID(),
            "第一场",
            100,
            List.of(
                type(UUID.randomUUID(), "普通票", 60),
                type(UUID.randomUUID(), "优惠票", 60)));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsFirstSessionOutsideSevenDays() {
    var session =
        new Requests.SessionDraft(
            UUID.randomUUID(),
            "太远的场次",
            NOW.plusDays(8),
            NOW.plusDays(8).plusHours(2),
            "教室",
            100,
            NOW.plusHours(1),
            NOW.plusHours(7),
            List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsSalesOpenInThePast() {
    var session =
        new Requests.SessionDraft(
            UUID.randomUUID(),
            "第一场",
            NOW.plusHours(8),
            NOW.plusHours(10),
            "教室",
            100,
            NOW.minusMinutes(1),
            NOW.plusHours(7),
            List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsMissingNameWhenComplete() {
    var session = session(UUID.randomUUID(), "第一场", 100, List.of(type(UUID.randomUUID(), "普通票", 100)));
    var draft = new Requests.Draft(0L, null, UUID.randomUUID(), null, List.of(session));
    assertThatThrownBy(() -> DomainRules.draft(draft, true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsMissingCategoryWhenComplete() {
    var session = session(UUID.randomUUID(), "第一场", 100, List.of(type(UUID.randomUUID(), "普通票", 100)));
    var draft = new Requests.Draft(0L, "测试活动", null, null, List.of(session));
    assertThatThrownBy(() -> DomainRules.draft(draft, true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsEmptySessionsWhenComplete() {
    var draft = new Requests.Draft(0L, "测试活动", UUID.randomUUID(), null, List.of());
    assertThatThrownBy(() -> DomainRules.draft(draft, true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsIncompleteSessionFields() {
    var incomplete =
        new Requests.SessionDraft(
            UUID.randomUUID(),
            null,
            NOW.plusHours(8),
            NOW.plusHours(10),
            null,
            null,
            null,
            null,
            List.of());
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(incomplete)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsIncompleteTicketTypeFields() {
    var incompleteType = new Requests.TicketTypeDraft(UUID.randomUUID(), null, null, null, false);
    var session = session(UUID.randomUUID(), "第一场", 100, List.of(incompleteType));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftRejectsDuplicateTicketTypeIdsAndNames() {
    var typeId = UUID.randomUUID();
    var first = type(typeId, "普通票", 50);
    var second = type(UUID.randomUUID(), "普通票", 50);
    var session = session(UUID.randomUUID(), "第一场", 100, List.of(first, second));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .isInstanceOf(ApiException.class);

    var third = type(UUID.randomUUID(), "普通票", 50);
    var fourth = type(UUID.randomUUID(), "普通票", 50);
    var another = session(UUID.randomUUID(), "第二场", 100, List.of(third, fourth));
    assertThatThrownBy(() -> DomainRules.draft(draft(List.of(another)), true, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void draftAcceptsFirstSessionExactlySevenDaysAway() {
    var session =
        new Requests.SessionDraft(
            UUID.randomUUID(),
            "第七天场次",
            NOW.plusDays(7),
            NOW.plusDays(7).plusHours(2),
            "教室",
            100,
            NOW.plusHours(1),
            NOW.plusHours(7),
            List.of(type(UUID.randomUUID(), "普通票", 100)));
    assertThatCode(() -> DomainRules.draft(draft(List.of(session)), true, NOW_MS))
        .doesNotThrowAnyException();
  }

  @Test
  void csvHandlesEmptyStringAndAllFormulaPrefixes() {
    assertThat(DomainRules.csv("")).isEqualTo("\"\"");
    assertThat(DomainRules.csv("+x")).isEqualTo("\"'+x\"");
    assertThat(DomainRules.csv("-x")).isEqualTo("\"'-x\"");
    assertThat(DomainRules.csv("\tx")).isEqualTo("\"'\tx\"");
    assertThat(DomainRules.csv("\rx")).isEqualTo("\"'\rx\"");
  }

  @Test
  void draftRejectsMoreThanTwentySessions() {
    List<Requests.SessionDraft> sessions = new ArrayList<>();
    for (int i = 0; i < 21; i++)
      sessions.add(
          session(
              UUID.randomUUID(),
              "场次" + i,
              100,
              List.of(type(UUID.randomUUID(), "普通票", 100))));
    assertThatThrownBy(() -> DomainRules.draft(draft(sessions), false, NOW_MS))
        .isInstanceOf(ApiException.class);
  }

  private Requests.Draft draft(List<Requests.SessionDraft> sessions) {
    return new Requests.Draft(0L, "测试活动", UUID.randomUUID(), null, sessions);
  }

  private Requests.SessionDraft session(
      UUID id, String name, int capacity, List<Requests.TicketTypeDraft> types) {
    return new Requests.SessionDraft(
        id,
        name,
        NOW.plusHours(8),
        NOW.plusHours(10),
        "教室",
        capacity,
        NOW.plusHours(1),
        NOW.plusHours(7),
        types);
  }

  private Requests.TicketTypeDraft type(UUID id, String name, int capacity) {
    return new Requests.TicketTypeDraft(id, name, capacity, 1_000L, false);
  }
}
