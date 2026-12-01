package vn.rikkei.cinemabox.booking;

import java.time.LocalDateTime;

public record BookingDetailResponse(
        Long id,
        String customerName,
        String movieTitle,
        LocalDateTime startTime,
        Integer quantity,
        Long totalAmount,
        String status) {

    public static BookingDetailResponse from(Booking booking) {
        return new BookingDetailResponse(
                booking.getId(),
                booking.getCustomer().getFullName(),
                booking.getShowtime().getMovie().getTitle(),
                booking.getShowtime().getStartTime(),
                booking.getQuantity(),
                booking.getTotalAmount(),
                booking.getStatus());
    }
}
