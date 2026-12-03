package com.campus.ticketing.exp4;

import static com.campus.ticketing.common.EntityRecords.*;
import static com.campus.ticketing.service.core.BusinessSupport.id;
import static com.campus.ticketing.service.core.BusinessSupport.normalize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campus.ticketing.common.*;
import com.campus.ticketing.dto.requests.Requests;
import com.campus.ticketing.entity.*;
import com.campus.ticketing.service.core.BusinessSupport;
import com.campus.ticketing.service.core.IdentityUseCases;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * 实验四集成测试：真实 Spring 上下文 + MockMvc + 本机 MySQL/Redis。
 *
 * <p>测试自行创建 it_ 前缀账号、活动、场次、票种和检票授权，不依赖演示账号或用户数据。
 * 测试方法使用事务回滚业务数据；@AfterAll 只清理测试夹具。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-connected")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PurchaseFlowIntegrationTest {
  private static final String PASSWORD = "ItTest12345";
  private static final String SUFFIX = Long.toString(System.currentTimeMillis(), 36);
  private static final String PARTICIPANT = "it_participant_" + SUFFIX;
  private static final String ORGANIZER = "it_organizer_" + SUFFIX;
  private static final String CHECKER = "it_checker_" + SUFFIX;

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired BusinessSupport b;
  @Autowired IdentityUseCases identity;
  @Autowired NamedParameterJdbcTemplate jdbc;

  private UUID participantId;
  private UUID organizerId;
  private UUID checkerId;
  private UUID participantPhoneId;
  private UUID organizerPhoneId;
  private UUID categoryId;
  private UUID eventId;
  private UUID sessionId;
  private UUID ticketTypeId;
  private UUID assignmentId;

  @BeforeAll
  void createFixture() {
    b.write(
        () -> {
          long now = b.now();
          long start = now + Duration.ofHours(1).toMillis();
          long end = now + Duration.ofHours(3).toMillis();

          participantPhoneId = insertPhone("199" + phoneSuffix(0), now);
          organizerPhoneId = insertPhone("199" + phoneSuffix(1), now);
          participantId = insertUser(participantPhoneId, PARTICIPANT, "PARTICIPANT", now);
          organizerId = insertUser(organizerPhoneId, ORGANIZER, "ORGANIZER", now);
          checkerId = insertUser(null, CHECKER, "CHECKER", now);

          categoryId = id();
          String categoryName = "集成测试类别_" + SUFFIX;
          b.db()
              .insert(
                  new CategoryEntity(
                      categoryId,
                      categoryName,
                      normalize(categoryName),
                      true,
                      0L,
                      now,
                      now));

          eventId = id();
          String eventName = "集成测试活动_" + SUFFIX;
          b.db()
              .insert(
                  new EventEntity(
                      eventId,
                      organizerId,
                      "PUBLISHED",
                      eventName,
                      categoryId,
                      categoryName,
                      "集成测试活动",
                      null,
                      now,
                      now,
                      null,
                      null,
                      null,
                      "PENDING",
                      now,
                      now,
                      0L,
                      null));

          sessionId = id();
          b.db()
              .insert(
                  new EventSessionEntity(
                      sessionId,
                      eventId,
                      "集成测试场次",
                      start,
                      end,
                      "集成测试教室",
                      100,
                      now - Duration.ofMinutes(10).toMillis(),
                      now + Duration.ofMinutes(30).toMillis(),
                      "PENDING",
                      null,
                      0L));

          ticketTypeId = id();
          b.db()
              .insert(
                  new TicketTypeEntity(
                      ticketTypeId, sessionId, "集成测试票", 100, 1_000L, false, null, 0L));

          assignmentId = id();
          b.db()
              .insert(
                  new CheckerAssignmentEntity(
                      assignmentId, checkerId, sessionId, organizerId, now, null, null));
          return null;
        });
  }

  @AfterAll
  void cleanupFixture() {
    // 正常情况下业务数据由 @Transactional 回滚；这里兜底清理，只动本次 it_ 夹具。
    Map<String, Object> p = new HashMap<>();
    p.put("participant", participantId.toString());
    p.put("organizer", organizerId.toString());
    p.put("checker", checkerId.toString());
    p.put("participantPhone", participantPhoneId.toString());
    p.put("organizerPhone", organizerPhoneId.toString());
    p.put("category", categoryId.toString());
    p.put("event", eventId.toString());
    p.put("session", sessionId.toString());
    p.put("type", ticketTypeId.toString());
    p.put("assignment", assignmentId.toString());

    try {
      jdbc.update("DELETE FROM checkins WHERE order_id IN (SELECT id FROM orders WHERE user_id = :participant)", p);
      jdbc.update("DELETE FROM tickets WHERE order_id IN (SELECT id FROM orders WHERE user_id = :participant)", p);
      jdbc.update("DELETE FROM payment_attempts WHERE order_id IN (SELECT id FROM orders WHERE user_id = :participant)", p);
      jdbc.update("DELETE FROM registration_requests WHERE user_id = :participant", p);
      jdbc.update("DELETE FROM job_items WHERE order_id IN (SELECT id FROM orders WHERE user_id = :participant)", p);
      jdbc.update("DELETE FROM orders WHERE user_id = :participant", p);
      jdbc.update("DELETE FROM jobs WHERE event_id = :event", p);
      jdbc.update("DELETE FROM checker_assignments WHERE id = :assignment", p);
      jdbc.update("DELETE FROM ticket_types WHERE id = :type", p);
      jdbc.update("DELETE FROM event_sessions WHERE id = :session", p);
      jdbc.update("DELETE FROM events WHERE id = :event", p);
      jdbc.update("DELETE FROM categories WHERE id = :category", p);
      jdbc.update("DELETE FROM login_sessions WHERE user_id IN (:participant, :organizer, :checker)", p);
      jdbc.update("DELETE FROM operation_records WHERE actor_id IN (:participant, :organizer, :checker)", p);
      jdbc.update("DELETE FROM messages WHERE recipient_id IN (:participant, :organizer, :checker)", p);
      jdbc.update("DELETE FROM audit_logs WHERE actor_id IN (:participant, :organizer, :checker)", p);
      jdbc.update("DELETE FROM users WHERE id IN (:participant, :organizer, :checker)", p);
      jdbc.update("DELETE FROM phone_identities WHERE id IN (:participantPhone, :organizerPhone)", p);
    } catch (Exception ignored) {
      // 清理失败不能掩盖测试结论；测试数据使用 it_ 前缀，可人工识别。
    }
  }

  @Test
  @Transactional
  void participantCanRegisterPayAndCheckerCanCheckIn() throws Exception {
    Login participant = login(PARTICIPANT);

    MvcResult registration =
        mvc.perform(
                withCsrf(post("/api/me/registrations"), participant)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .content(
                        json.writeValueAsString(
                            new Requests.Registration(
                                UUID.randomUUID(), sessionId, ticketTypeId, "集成测试报名"))))
            .andExpect(status().isCreated())
            .andReturn();

    UUID orderId = uuidAt(registration, "data", "current", "id");
    assertThat(orderStatus(orderId)).isEqualTo("UNPAID");

    MvcResult payment =
        mvc.perform(
                withCsrf(post("/api/me/orders/{orderId}/payment-attempts", orderId), participant)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .content(
                        json.writeValueAsString(new Requests.Attempt(UUID.randomUUID()))))
            .andExpect(status().isCreated())
            .andReturn();

    UUID ticketId = uuidAt(payment, "data", "ticket", "id");
    assertThat(orderStatus(orderId)).isEqualTo("REGISTERED");
    assertThat(ticketStatus(orderId)).isEqualTo("VALID");

    Login checker = login(CHECKER);
    mvc.perform(
            withCsrf(post("/api/checker/ticket-previews"), checker)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content(json.writeValueAsString(new Requests.Ticket(ticketId))))
        .andExpect(status().isOk());

    MvcResult firstCheckin =
        mvc.perform(
                withCsrf(post("/api/checker/checkins"), checker)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .content(json.writeValueAsString(new Requests.Ticket(ticketId))))
            .andExpect(status().isCreated())
            .andReturn();

    MvcResult replay =
        mvc.perform(
                withCsrf(post("/api/checker/checkins"), checker)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .content(json.writeValueAsString(new Requests.Ticket(ticketId))))
            .andExpect(status().isOk())
            .andReturn();

    assertThat(json.readTree(firstCheckin.getResponse().getContentAsString())
            .path("data").path("replayed").asBoolean())
        .isFalse();
    assertThat(json.readTree(replay.getResponse().getContentAsString())
            .path("data").path("replayed").asBoolean())
        .isTrue();

    assertThat(orderStatus(orderId)).isEqualTo("CHECKED_IN");
    assertThat(ticketStatus(orderId)).isEqualTo("CHECKED");
    assertThat(checkinCount(orderId)).isEqualTo(1);
  }

  private Login login(String username) throws Exception {
    Csrf csrf = csrf();
    MvcResult result =
        mvc.perform(
                post("/api/auth/login")
                    .cookie(csrf.cookie())
                    .header("X-CSRF-TOKEN", csrf.token())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(new Requests.Login(username, PASSWORD))))
            .andExpect(status().isOk())
            .andReturn();

    Cookie session = result.getResponse().getCookie("TICKET_SESSION");
    assertThat(session).isNotNull();
    return new Login(session, csrf());
  }

  private Csrf csrf() throws Exception {
    MvcResult result =
        mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
    String token =
        json.readTree(result.getResponse().getContentAsString())
            .path("data")
            .path("token")
            .asText();
    Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
    assertThat(cookie).isNotNull();
    return new Csrf(cookie, token);
  }

  private MockHttpServletRequestBuilder withCsrf(
      MockHttpServletRequestBuilder builder, Login login) {
    return builder.cookie(login.csrf().cookie(), login.session()).header("X-CSRF-TOKEN", login.csrf().token());
  }

  private UUID uuidAt(MvcResult result, String... path) throws Exception {
    var node = json.readTree(result.getResponse().getContentAsString());
    for (String part : path) node = node.path(part);
    return UUID.fromString(node.asText());
  }

  private String orderStatus(UUID orderId) {
    return jdbc.queryForObject(
        "SELECT status FROM orders WHERE id = :id",
        Map.of("id", orderId.toString()),
        String.class);
  }

  private String ticketStatus(UUID orderId) {
    return jdbc.queryForObject(
        "SELECT status FROM tickets WHERE order_id = :id",
        Map.of("id", orderId.toString()),
        String.class);
  }

  private int checkinCount(UUID orderId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM checkins WHERE order_id = :id",
        Map.of("id", orderId.toString()),
        Integer.class);
  }

  private UUID insertPhone(String phone, long now) {
    UUID phoneId = id();
    b.db()
        .insert(
            new PhoneIdentityEntity(
                phoneId, phone, 0, null, null, now, 0L));
    return phoneId;
  }

  private UUID insertUser(UUID phoneId, String username, String role, long now) {
    UUID userId = id();
    b.db()
        .insert(
            new UserEntity(
                userId,
                username,
                normalize(username),
                null,
                null,
                phoneId,
                identity.passwordEncoder().encode(PASSWORD),
                role,
                null,
                true,
                false,
                null,
                null,
                now,
                now,
                0L,
                null));
    return userId;
  }

  private static String phoneSuffix(int offset) {
    long base = Math.abs(System.nanoTime() / 1_000L) % 100_000_000L;
    return String.format("%08d", (base + offset) % 100_000_000L);
  }

  private record Csrf(Cookie cookie, String token) {}

  private record Login(Cookie session, Csrf csrf) {}
}
