package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
class Phase1VerificationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private String readSql(String relativePath) throws Exception {
        return Files.readString(Path.of(relativePath), StandardCharsets.UTF_8);
    }

    // ==================== SQL INTERN ====================

    @Test
    void sqlI1PhimDai() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readSql("sql/intern/i1_phim_dai.sql"));
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).keySet()).containsExactly("TITLE", "GENRE", "DURATION_MIN");
        assertThat(rows).extracting(r -> r.get("TITLE"))
                .containsExactly("Lời Hứa Năm Ấy", "Ba Chàng Ngốc Ở Đà Lạt", "Nụ Cười Mùa Thu");
    }

    @Test
    void sqlI2SuatTheoGia() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readSql("sql/intern/i2_suat_theo_gia.sql"));
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).keySet()).containsExactly("TITLE", "ROOM_NAME", "START_TIME", "PRICE");
        assertThat(rows).extracting(r -> ((Number) r.get("PRICE")).longValue())
                .containsExactly(110000L, 100000L, 90000L);
    }

    @Test
    void sqlI3VeDaHuy() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readSql("sql/intern/i3_ve_da_huy.sql"));
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).keySet()).containsExactly("BOOKING_ID", "FULL_NAME", "EMAIL", "TITLE", "CREATED_AT");
        assertThat(rows).extracting(r -> ((Number) r.get("BOOKING_ID")).longValue())
                .containsExactly(8L, 3L);
    }

    // ==================== SQL FRESHER ====================

    @Test
    void sqlF1PromotionsConstraints() throws Exception {
        try {
            jdbc.execute(readSql("sql/fresher/f1_promotions.sql"));

            // Valid insert without movie_id and without created_at (default CURRENT_TIMESTAMP)
            jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('SUMMER10', 10, NULL, DATE '2026-12-01', DATE '2026-12-31')
                    """);
            // Valid insert with movie_id and valid_to == valid_from and boundary discount 1 / 50
            jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('FLASH50', 50, 1, DATE '2026-12-10', DATE '2026-12-10')
                    """);
            jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('MINI1', 1, 2, DATE '2026-12-01', DATE '2026-12-02')
                    """);

            Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM promotions WHERE created_at IS NOT NULL", Integer.class);
            assertThat(count).isEqualTo(3);

            // Duplicate code
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('SUMMER10', 20, NULL, DATE '2026-12-01', DATE '2026-12-31')
                    """)).isInstanceOf(DataAccessException.class);

            // Code too long (> 20)
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('123456789012345678901', 20, NULL, DATE '2026-12-01', DATE '2026-12-31')
                    """)).isInstanceOf(DataAccessException.class);

            // Null code
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES (NULL, 20, NULL, DATE '2026-12-01', DATE '2026-12-31')
                    """)).isInstanceOf(DataAccessException.class);

            // discount_percent = 0 or 51
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('BAD0', 0, NULL, DATE '2026-12-01', DATE '2026-12-31')
                    """)).isInstanceOf(DataAccessException.class);
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('BAD51', 51, NULL, DATE '2026-12-01', DATE '2026-12-31')
                    """)).isInstanceOf(DataAccessException.class);

            // Invalid movie_id FK
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('BADFK', 15, 9999, DATE '2026-12-01', DATE '2026-12-31')
                    """)).isInstanceOf(DataAccessException.class);

            // valid_to < valid_from
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to)
                    VALUES ('BADDATE', 15, NULL, DATE '2026-12-10', DATE '2026-12-09')
                    """)).isInstanceOf(DataAccessException.class);

            // Explicit NULL created_at
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to, created_at)
                    VALUES ('NULLTS', 15, NULL, DATE '2026-12-01', DATE '2026-12-10', NULL)
                    """)).isInstanceOf(DataAccessException.class);
        } finally {
            jdbc.execute("DROP TABLE IF EXISTS promotions");
        }
    }

    @Test
    @Transactional
    void sqlF2DoanhThuTheoPhong() throws Exception {
        // Also insert an empty room with 0 showtimes to verify LEFT JOIN + COALESCE = 0
        jdbc.update("INSERT INTO rooms (name, total_seats) VALUES ('Phòng Trống', 50)");

        List<Map<String, Object>> rows = jdbc.queryForList(readSql("sql/fresher/f2_doanh_thu_theo_phong.sql"));
        assertThat(rows).hasSize(5);
        assertThat(rows.get(0).keySet()).containsExactly("ROOM_NAME", "SO_SUAT", "DOANH_THU");
        assertThat(rows).extracting(r -> r.get("ROOM_NAME"))
                .containsExactly("Phòng IMAX", "Phòng 1", "Phòng 3", "Phòng 2", "Phòng Trống");
        assertThat(rows).extracting(r -> ((Number) r.get("SO_SUAT")).longValue())
                .containsExactly(4L, 4L, 3L, 3L, 0L);
        assertThat(rows).extracting(r -> ((Number) r.get("DOANH_THU")).longValue())
                .containsExactly(1254000L, 1090000L, 451500L, 415000L, 0L);
    }

    @Test
    void sqlF3PhimBanChay() throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(readSql("sql/fresher/f3_phim_ban_chay.sql"));
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).keySet()).containsExactly("TITLE", "SO_LUOT_DAT", "TONG_VE");
        assertThat(rows).extracting(r -> r.get("TITLE"))
                .containsExactly("Biệt Đội Sấm Sét", "Hành Tinh Cát Đỏ", "Nụ Cười Mùa Thu");
        assertThat(rows).extracting(r -> ((Number) r.get("SO_LUOT_DAT")).longValue())
                .containsExactly(3L, 2L, 2L);
        assertThat(rows).extracting(r -> ((Number) r.get("TONG_VE")).longValue())
                .containsExactly(9L, 8L, 3L);
    }

    // ==================== BOOKING DETAIL API ====================

    @Test
    void getBookingByIdReturnsExact7Fields() throws Exception {
        mvc.perform(get("/api/bookings/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.customerName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.movieTitle").value("Hành Tinh Cát Đỏ"))
                .andExpect(jsonPath("$.startTime").value("2026-12-04T20:30:00"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(180000))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void getBookingByIdNotFoundReturns404() throws Exception {
        mvc.perform(get("/api/bookings/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/bookings/9999"));
    }

    // ==================== CUSTOMER API ====================

    @Test
    @Transactional
    void createCustomerSuccessWithDefaultMemberLevel() throws Exception {
        String body = """
                {
                  "fullName": "Trần Thị Thu",
                  "email": "thu.tran@example.com",
                  "phone": "0912345678"
                }
                """;
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.fullName").value("Trần Thị Thu"))
                .andExpect(jsonPath("$.email").value("thu.tran@example.com"))
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
    }

    @Test
    @Transactional
    void createCustomerValidationFailedReturnsDetails() throws Exception {
        String body = """
                {
                  "fullName": "   ",
                  "email": "not-an-email",
                  "phone": "12345",
                  "memberLevel": "VIP"
                }
                """;
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.path").value("/api/customers"))
                .andExpect(jsonPath("$.details", hasSize(4)))
                .andExpect(jsonPath("$.details[*].field",
                        containsInAnyOrder("fullName", "email", "phone", "memberLevel")));
    }

    @Test
    @Transactional
    void createCustomerDuplicateEmailReturns409() throws Exception {
        String body = """
                {
                  "fullName": "Trùng Email",
                  "email": "an.nguyen@example.com",
                  "phone": "0988777666",
                  "memberLevel": "GOLD"
                }
                """;
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.path").value("/api/customers"));
    }

    @Test
    void createCustomerInvalidJsonReturns400() throws Exception {
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.path").value("/api/customers"));
    }

    @Test
    void getCustomerByIdSuccessAndNotFound() throws Exception {
        mvc.perform(get("/api/customers/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.fullName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.memberLevel").value("GOLD"));

        mvc.perform(get("/api/customers/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void listCustomersPaginationSortingAndErrors() throws Exception {
        // Default page=0, size=5, sorted by createdAt DESC -> newest is id=8 (Bùi Thanh Lan)
        mvc.perform(get("/api/customers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(8))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content", hasSize(5)))
                .andExpect(jsonPath("$.content[0].id").value(8))
                .andExpect(jsonPath("$.content[4].id").value(4));

        // Page beyond total pages -> 200 with empty content
        mvc.perform(get("/api/customers?page=5&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(8))
                .andExpect(jsonPath("$.totalPages").value(2));

        // Invalid page/size -> 400 BAD_REQUEST
        mvc.perform(get("/api/customers?page=-1&size=5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?page=0&size=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?page=0&size=21"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?page=abc&size=5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }
}
