package vn.rikkei.cinemabox.booking;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record CreateBookingRequest(
        @NotNull(message = "Mã khách hàng không được để trống")
        Long customerId,

        @NotNull(message = "Mã suất chiếu không được để trống")
        Long showtimeId,

        @NotNull(message = "Số lượng vé không được để trống")
        @Min(value = 1, message = "Số lượng vé phải từ 1 đến 8")
        @Max(value = 8, message = "Số lượng vé phải từ 1 đến 8")
        Integer quantity) {
}
