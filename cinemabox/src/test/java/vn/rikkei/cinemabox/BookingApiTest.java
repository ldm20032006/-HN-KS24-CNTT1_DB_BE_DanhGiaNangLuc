package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {

    private static final long GOLD_CUSTOMER_ID = 1L;
    private static final long STANDARD_CUSTOMER_ID = 2L;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    private long insertTempShowtime(long price, int availableSeats) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO showtimes (movie_id, room_id, start_time, price, available_seats) VALUES (?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, 1L);
            ps.setLong(2, 1L);
            ps.setTimestamp(3, Timestamp.valueOf(LocalDateTime.of(2026, 12, 20, 20, 0)));
            ps.setLong(4, price);
            ps.setInt(5, availableSeats);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        assertThat(key).isNotNull();
        return key.longValue();
    }

    private void cleanupTempShowtime(long showtimeId) {
        jdbc.update("DELETE FROM bookings WHERE showtime_id = ?", showtimeId);
        jdbc.update("DELETE FROM showtimes WHERE id = ?", showtimeId);
    }

    private int getAvailableSeats(long showtimeId) {
        Integer seats = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = ?", Integer.class, showtimeId);
        assertThat(seats).isNotNull();
        return seats;
    }

    private int getConfirmedTicketsSold(long showtimeId) {
        Integer sold = jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, showtimeId);
        assertThat(sold).isNotNull();
        return sold;
    }

    private int countBookingsForShowtime(long showtimeId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ?", Integer.class, showtimeId);
        assertThat(count).isNotNull();
        return count;
    }

    private int countConfirmedWithoutPaymentRef(long showtimeId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED' AND (payment_ref IS NULL OR TRIM(payment_ref) = '')",
                Integer.class, showtimeId);
        assertThat(count).isNotNull();
        return count;
    }

    private String bookingJson(Long customerId, Long showtimeId, Integer quantity) {
        return """
                {
                  "customerId": %s,
                  "showtimeId": %s,
                  "quantity": %s
                }
                """.formatted(customerId, showtimeId, quantity);
    }

    // ==================== 1. ĐẶT VÉ THÀNH CÔNG (STANDARD & GOLD) ====================

    @Test
    void createBookingSuccessForStandardAndGoldWithFloorDiscount() throws Exception {
        // Giá lẻ 99.999đ để kiểm chứng khách GOLD giảm 15% làm tròn xuống tới đồng:
        // 99.999 * 85 / 100 = 84.999,15 -> 84.999đ
        long showtimeId = insertTempShowtime(99_999L, 10);
        try {
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 2)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.length()").value(8))
                    .andExpect(jsonPath("$.id").isNumber())
                    .andExpect(jsonPath("$.customerId").value(STANDARD_CUSTOMER_ID))
                    .andExpect(jsonPath("$.showtimeId").value(showtimeId))
                    .andExpect(jsonPath("$.quantity").value(2))
                    .andExpect(jsonPath("$.totalAmount").value(199_998))
                    .andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.paymentRef", startsWith("PAY-")))
                    .andExpect(jsonPath("$.createdAt", matchesPattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}$")));

            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(GOLD_CUSTOMER_ID, showtimeId, 1)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.customerId").value(GOLD_CUSTOMER_ID))
                    .andExpect(jsonPath("$.totalAmount").value(84_999))
                    .andExpect(jsonPath("$.status").value("CONFIRMED"))
                    .andExpect(jsonPath("$.paymentRef", startsWith("PAY-")));

            assertThat(getAvailableSeats(showtimeId)).isEqualTo(7);
            assertThat(getConfirmedTicketsSold(showtimeId)).isEqualTo(3);
            assertThat(countConfirmedWithoutPaymentRef(showtimeId)).isZero();
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    // ==================== 2. VALIDATION & JSON HỎNG ====================

    @Test
    void createBookingValidationFailedAndMalformedJsonReturn400() throws Exception {
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details", hasSize(3)))
                .andExpect(jsonPath("$.details[*].field",
                        containsInAnyOrder("customerId", "showtimeId", "quantity")));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingJson(STANDARD_CUSTOMER_ID, 1L, 0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("quantity"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingJson(STANDARD_CUSTOMER_ID, 1L, 9)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("quantity"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{malformed-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }

    // ==================== 3. KHÔNG TÌM THẤY KHÁCH / SUẤT ====================

    @Test
    void createBookingNotFoundReturns404() throws Exception {
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingJson(9999L, 1L, 1)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingJson(STANDARD_CUSTOMER_ID, 9999L, 1)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    // ==================== 4. BIÊN SỐ GHẾ & KHÔNG ĐỦ GHẾ ====================

    @Test
    void createBookingExactRemainingSeatsSucceedsAndExceedingReturns409() throws Exception {
        long showtimeId = insertTempShowtime(80_000L, 3);
        try {
            // Vượt quá số ghế còn lại -> 409 NOT_ENOUGH_SEATS, dữ liệu không đổi
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 4)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

            assertThat(getAvailableSeats(showtimeId)).isEqualTo(3);
            assertThat(countBookingsForShowtime(showtimeId)).isZero();

            // Đặt đúng bằng số ghế còn lại -> 201
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 3)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.quantity").value(3))
                    .andExpect(jsonPath("$.status").value("CONFIRMED"));

            assertThat(getAvailableSeats(showtimeId)).isZero();
            assertThat(getConfirmedTicketsSold(showtimeId)).isEqualTo(3);

            // Hết ghế -> 409 NOT_ENOUGH_SEATS
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 1)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

            assertThat(getAvailableSeats(showtimeId)).isZero();
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    // ==================== 5. THANH TOÁN BỊ TỪ CHỐI -> ROLLBACK ====================

    @Test
    void createBookingPaymentFailedReturns402AndRollsBackDatabase() throws Exception {
        // 250.000 * 5 = 1.250.000 > hạn mức 1.000.000 của FakePaymentGateway
        long showtimeId = insertTempShowtime(250_000L, 10);
        try {
            mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 5)))
                    .andExpect(status().isPaymentRequired())
                    .andExpect(jsonPath("$.status").value(402))
                    .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"))
                    .andExpect(jsonPath("$.path").value("/api/bookings"));

            // Kiểm chứng rollback thực sự trong CSDL
            assertThat(getAvailableSeats(showtimeId)).isEqualTo(10);
            assertThat(countBookingsForShowtime(showtimeId)).isZero();
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    // ==================== 6. HỦY VÉ & HỦY ĐỒNG THỜI ====================

    @Test
    void cancelBookingFlowAndConcurrentDoubleCancel() throws Exception {
        long showtimeId = insertTempShowtime(80_000L, 10);
        try {
            // Tạo vé 3 ghế -> còn 7 ghế
            MvcResult created = mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 3)))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode createdJson = objectMapper.readTree(created.getResponse().getContentAsString());
            long bookingId = createdJson.get("id").asLong();
            assertThat(getAvailableSeats(showtimeId)).isEqualTo(7);

            // Hủy vé thành công -> 200, status CANCELLED, trả lại 3 ghế
            mvc.perform(post("/api/bookings/{id}/cancel", bookingId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(8))
                    .andExpect(jsonPath("$.id").value(bookingId))
                    .andExpect(jsonPath("$.customerId").value(STANDARD_CUSTOMER_ID))
                    .andExpect(jsonPath("$.showtimeId").value(showtimeId))
                    .andExpect(jsonPath("$.quantity").value(3))
                    .andExpect(jsonPath("$.status").value("CANCELLED"));

            assertThat(getAvailableSeats(showtimeId)).isEqualTo(10);

            // Hủy lại lần 2 -> 409 INVALID_STATE, không cộng thêm ghế
            mvc.perform(post("/api/bookings/{id}/cancel", bookingId))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.error").value("INVALID_STATE"));

            assertThat(getAvailableSeats(showtimeId)).isEqualTo(10);

            // Hủy vé không tồn tại -> 404 NOT_FOUND
            mvc.perform(post("/api/bookings/{id}/cancel", 9999L))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error").value("NOT_FOUND"));

            // Hủy đồng thời 2 luồng trên cùng 1 vé -> chỉ 1 thành công (200), 1 thất bại (409)
            MvcResult second = mvc.perform(post("/api/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 4)))
                    .andExpect(status().isCreated())
                    .andReturn();
            long secondBookingId = objectMapper.readTree(second.getResponse().getContentAsString())
                    .get("id").asLong();
            assertThat(getAvailableSeats(showtimeId)).isEqualTo(6);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            try {
                List<Future<Integer>> futures = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        start.await();
                        return mvc.perform(post("/api/bookings/{id}/cancel", secondBookingId))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                start.countDown();

                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> f : futures) {
                    statuses.add(f.get(15, TimeUnit.SECONDS));
                }
                assertThat(statuses).containsExactlyInAnyOrder(200, 409);
                assertThat(getAvailableSeats(showtimeId)).isEqualTo(10);
            } finally {
                pool.shutdownNow();
            }
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    // ==================== 7. RÀNG BUỘC DB CHỐNG GHẾ ÂM ====================

    @Test
    void databaseCheckConstraintRejectsNegativeAvailableSeats() {
        long showtimeId = insertTempShowtime(80_000L, 5);
        try {
            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE showtimes SET available_seats = -1 WHERE id = ?", showtimeId))
                    .isInstanceOf(DataAccessException.class);
            assertThat(getAvailableSeats(showtimeId)).isEqualTo(5);
        } finally {
            cleanupTempShowtime(showtimeId);
        }
    }

    // ==================== 8. ĐỒNG THỜI TRÊN 1 SUẤT CHIẾU ====================

    @Test
    void concurrentBookingsSingleShowtimeNeverOversellOrFalseReject() throws Exception {
        int initialSeats = 10;
        int totalRequests = 12; // Mỗi request đặt 2 vé -> tối đa 5 thành công, 7 hết ghế
        long showtimeId = insertTempShowtime(80_000L, initialSeats);

        ExecutorService pool = Executors.newFixedThreadPool(totalRequests);
        CountDownLatch ready = new CountDownLatch(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < totalRequests; i++) {
                long customerId = (i % 2 == 0) ? STANDARD_CUSTOMER_ID : GOLD_CUSTOMER_ID;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bookingJson(customerId, showtimeId, 2)))
                            .andReturn().getResponse().getStatus();
                }));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int createdCount = 0;
            int conflictCount = 0;
            for (Future<Integer> f : futures) {
                int code = f.get(30, TimeUnit.SECONDS);
                if (code == 201) {
                    createdCount++;
                } else if (code == 409) {
                    conflictCount++;
                } else {
                    throw new AssertionError("Mã trạng thái không mong đợi: " + code);
                }
            }

            assertThat(createdCount).isEqualTo(5);
            assertThat(conflictCount).isEqualTo(7);

            int remaining = getAvailableSeats(showtimeId);
            int sold = getConfirmedTicketsSold(showtimeId);
            assertThat(remaining).isZero();
            assertThat(sold).isEqualTo(10);
            assertThat(remaining + sold).isEqualTo(initialSeats);
            assertThat(countConfirmedWithoutPaymentRef(showtimeId)).isZero();
        } finally {
            pool.shutdownNow();
            cleanupTempShowtime(showtimeId);
        }
    }

    // ==================== 9. ĐỒNG THỜI TRÊN 2 SUẤT CHIẾU ====================

    @Test
    void concurrentBookingsTwoShowtimesKeepExactSeatsIndependently() throws Exception {
        long showtimeA = insertTempShowtime(80_000L, 6);  // 3 thành công x 2 vé
        long showtimeB = insertTempShowtime(90_000L, 8);  // 4 thành công x 2 vé
        int perShowtimeRequests = 8;
        int totalThreads = perShowtimeRequests * 2;

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futuresA = new ArrayList<>();
            List<Future<Integer>> futuresB = new ArrayList<>();

            for (int i = 0; i < perShowtimeRequests; i++) {
                futuresA.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeA, 2)))
                            .andReturn().getResponse().getStatus();
                }));
                futuresB.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bookingJson(GOLD_CUSTOMER_ID, showtimeB, 2)))
                            .andReturn().getResponse().getStatus();
                }));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            long createdA = 0;
            long conflictA = 0;
            for (Future<Integer> f : futuresA) {
                int code = f.get(30, TimeUnit.SECONDS);
                if (code == 201) createdA++;
                else if (code == 409) conflictA++;
                else throw new AssertionError("Showtime A nhận mã lạ: " + code);
            }

            long createdB = 0;
            long conflictB = 0;
            for (Future<Integer> f : futuresB) {
                int code = f.get(30, TimeUnit.SECONDS);
                if (code == 201) createdB++;
                else if (code == 409) conflictB++;
                else throw new AssertionError("Showtime B nhận mã lạ: " + code);
            }

            assertThat(createdA).isEqualTo(3);
            assertThat(conflictA).isEqualTo(5);
            assertThat(getAvailableSeats(showtimeA)).isZero();
            assertThat(getConfirmedTicketsSold(showtimeA)).isEqualTo(6);
            assertThat(countConfirmedWithoutPaymentRef(showtimeA)).isZero();

            assertThat(createdB).isEqualTo(4);
            assertThat(conflictB).isEqualTo(4);
            assertThat(getAvailableSeats(showtimeB)).isZero();
            assertThat(getConfirmedTicketsSold(showtimeB)).isEqualTo(8);
            assertThat(countConfirmedWithoutPaymentRef(showtimeB)).isZero();
        } finally {
            pool.shutdownNow();
            cleanupTempShowtime(showtimeA);
            cleanupTempShowtime(showtimeB);
        }
    }

    // ==================== 10. ĐỒNG THỜI LẪN THANH TOÁN LỖI ====================

    @Test
    void concurrentBookingsMixedWithPaymentFailuresKeepStatusAndDataAccurate() throws Exception {
        // Suất giá 250.000đ, 15 ghế:
        // - 5 request hợp lệ (2 vé = 500.000đ <= 1.000.000đ) -> tổng 10 ghế, tất cả phải 201
        // - 4 request thanh toán lỗi (5 vé = 1.250.000đ > 1.000.000đ) -> vì luôn còn >= 5 ghế, tất cả phải 402
        int initialSeats = 15;
        int validRequests = 5;
        int failingRequests = 4;
        int totalThreads = validRequests + failingRequests;
        long showtimeId = insertTempShowtime(250_000L, initialSeats);

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> validFutures = new ArrayList<>();
            List<Future<Integer>> failFutures = new ArrayList<>();

            for (int i = 0; i < failingRequests; i++) {
                failFutures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 5)))
                            .andReturn().getResponse().getStatus();
                }));
            }

            for (int i = 0; i < validRequests; i++) {
                validFutures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bookingJson(STANDARD_CUSTOMER_ID, showtimeId, 2)))
                            .andReturn().getResponse().getStatus();
                }));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            for (Future<Integer> f : validFutures) {
                assertThat(f.get(30, TimeUnit.SECONDS)).isEqualTo(201);
            }
            for (Future<Integer> f : failFutures) {
                assertThat(f.get(30, TimeUnit.SECONDS)).isEqualTo(402);
            }

            int remaining = getAvailableSeats(showtimeId);
            int sold = getConfirmedTicketsSold(showtimeId);
            assertThat(remaining).isEqualTo(5);
            assertThat(sold).isEqualTo(10);
            assertThat(remaining + sold).isEqualTo(initialSeats);
            assertThat(countBookingsForShowtime(showtimeId)).isEqualTo(validRequests);
            assertThat(countConfirmedWithoutPaymentRef(showtimeId)).isZero();
        } finally {
            pool.shutdownNow();
            cleanupTempShowtime(showtimeId);
        }
    }
}
