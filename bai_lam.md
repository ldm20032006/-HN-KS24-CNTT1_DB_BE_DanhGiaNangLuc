# Bài làm CinemaBox – Database + Backend

Họ tên: Lê Duy Minh
Mã sinh viên: B24DTCN368
Lớp:CNTT1

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/bookings/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Em sử dụng khóa ghi bi quan (**Pessimistic Write Lock** – `@Lock(LockModeType.PESSIMISTIC_WRITE)` tương ứng `SELECT ... FOR UPDATE` trong `ShowtimeRepository.findByIdForUpdate`) kết hợp với `@Transactional` trên `BookingService.create`, đồng thời bổ sung lớp phòng thủ ở tầng CSDL bằng ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql`. Khóa ở mức từng dòng `showtime` giúp các request cùng suất chiếu được xử lý tuần tự nên không xảy ra lost update hay từ chối nhầm `409 NOT_ENOUGH_SEATS` khi một request trước bị lỗi thanh toán, trong khi các suất chiếu khác nhau vẫn chạy song song bình thường. Với API hủy vé `POST /api/bookings/{id}/cancel`, em cũng khóa `Booking` trước rồi khóa `Showtime` theo thứ tự cố định để chống hủy trùng 2 lần và tránh deadlock. Cơ chế này đã được kiểm chứng bằng các test đa luồng (`ExecutorService` + `CountDownLatch`) trong `BookingApiTest` cho 1 suất, 2 suất song song, hủy đồng thời và đồng thời lẫn thanh toán lỗi.

### Cách bạn hoàn tác khi thanh toán lỗi

Trong `BookingService.create` (được đánh dấu `@Transactional`), sau khi khóa dòng `Showtime`, kiểm tra đủ ghế và trừ `available_seats` (kèm `saveAndFlush`), hệ thống mới gọi `PaymentGateway.charge(customerId, totalAmount)`. Khi cổng thanh toán từ chối, `FakePaymentGateway` ném `PaymentFailedException` (kế thừa `RuntimeException`); Spring nhận ngoại lệ unchecked này và tự động rollback toàn bộ transaction, khôi phục nguyên trạng `available_seats` và không lưu bất kỳ bản ghi `bookings` nào của giao dịch lỗi. Sau đó `GlobalExceptionHandler` bắt `PaymentFailedException` và trả về HTTP `402` với mã lỗi `PAYMENT_FAILED` đúng cấu trúc `ApiError`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

- Lớp `BookingApiTest` (`src/test/java/vn/rikkei/cinemabox/BookingApiTest.java`):
  1. `createBookingSuccessForStandardAndGoldWithFloorDiscount`: kiểm tra `POST /api/bookings` trả `201` đủ 8 trường cho khách STANDARD và khách GOLD giảm 15% làm tròn xuống tới đồng (giá lẻ `99.999đ` -> `84.999đ`), trừ đúng ghế và có `paymentRef`.
  2. `createBookingValidationFailedAndMalformedJsonReturn400`: kiểm tra thiếu trường bắt buộc, `quantity` ngoài khoảng `1..8` trả `400 VALIDATION_FAILED` kèm `details` đúng tên trường; JSON hỏng trả `400 BAD_REQUEST`.
  3. `createBookingNotFoundReturns404`: kiểm tra `customerId` hoặc `showtimeId` không tồn tại trả `404 NOT_FOUND`.
  4. `createBookingExactRemainingSeatsSucceedsAndExceedingReturns409`: kiểm tra đặt vượt ghế trả `409 NOT_ENOUGH_SEATS` và DB không đổi; đặt đúng bằng số ghế còn lại trả `201`; đặt tiếp khi hết ghế trả `409 NOT_ENOUGH_SEATS`.
  5. `createBookingPaymentFailedReturns402AndRollsBackDatabase`: kiểm tra giao dịch vượt hạn mức `1.000.000đ` trả `402 PAYMENT_FAILED` và xác nhận trực tiếp trên DB rằng `available_seats` giữ nguyên, không tạo bản ghi `bookings`.
  6. `cancelBookingFlowAndConcurrentDoubleCancel`: kiểm tra `POST /api/bookings/{id}/cancel` trả `200` (`CANCELLED`) và cộng lại ghế; hủy lại trả `409 INVALID_STATE`; hủy vé không tồn tại trả `404 NOT_FOUND`; 2 luồng hủy đồng thời chỉ 1 luồng `200` và 1 luồng `409`, không cộng ghế 2 lần.
  7. `databaseCheckConstraintRejectsNegativeAvailableSeats`: kiểm tra `UPDATE showtimes SET available_seats = -1` bị H2 từ chối nhờ ràng buộc `CHECK (available_seats >= 0)`.
  8. `concurrentBookingsSingleShowtimeNeverOversellOrFalseReject`: 12 luồng cùng đặt 2 vé vào suất 10 ghế -> đúng 5 luồng `201`, 7 luồng `409`, `available_seats = 0`, tổng ghế bảo toàn và mọi vé `CONFIRMED` đều có `payment_ref`.
  9. `concurrentBookingsTwoShowtimesKeepExactSeatsIndependently`: 16 luồng chia đều đặt đồng thời vào 2 suất chiếu khác nhau -> không suất nào bán vượt, số ghế khớp tuyệt đối từng suất.
  10. `concurrentBookingsMixedWithPaymentFailuresKeepStatusAndDataAccurate`: 9 luồng đặt đồng thời trên cùng 1 suất trộn lẫn 5 request hợp lệ và 4 request bị thanh toán từ chối -> tất cả request hợp lệ trả `201`, tất cả request lỗi trả `402`, số ghế và số vé trong DB khớp 100%.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Phân tích phương án chống bán vượt số ghế khi nhiều request đặt vé cùng lúc có gọi `FakePaymentGateway` (80ms) và trộn lẫn lỗi thanh toán `402`. | Gợi ý 2 cách: (1) Pessimistic Write Lock (`SELECT ... FOR UPDATE`) trong 1 `@Transactional`, hoặc (2) tách transaction (trừ ghế tạm rồi bù lại nếu thanh toán lỗi). | **Giữ cách 1 (Pessimistic Write Lock)** và **bỏ cách 2**, vì ở cách 2 khi một luồng thanh toán lỗi đang giữ tạm ghế sẽ khiến luồng hợp lệ đến sau bị từ chối nhầm `409 NOT_ENOUGH_SEATS`. Đã tự kiểm chứng bằng test `concurrentBookingsMixedWithPaymentFailuresKeepStatusAndDataAccurate` (5/5 request hợp lệ đều `201`, 4/4 request lỗi đều `402`). |
| 2 | Cách tính giảm giá 15% cho khách GOLD và xử lý định dạng ngày giờ `createdAt` trong `BookingResponse`. | Gợi ý nhân `0.85` bằng kiểu `double` hoặc `(baseAmount * 85L) / 100L`, và dùng `LocalDateTime` mặc định của Jackson. | **Sửa**: dùng hoàn toàn số nguyên `long` `(baseAmount * 85L) / 100L` để tránh sai số dấu phẩy động và luôn làm tròn xuống tới đồng; bổ sung `@JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")` cho `createdAt` để luôn có đủ giây. Đã kiểm chứng với giá lẻ `99.999đ` (`84.999đ`) và regex định dạng trong `createBookingSuccessForStandardAndGoldWithFloorDiscount`. |
| 3 | Cài đặt API hủy vé `POST /api/bookings/{id}/cancel` và tránh lỗi cộng ghế 2 lần khi hủy đồng thời. | Gợi ý dùng `findById` rồi kiểm tra trạng thái `CONFIRMED` và cộng lại `available_seats`. | **Sửa**: đổi sang khóa bi quan `findByIdForUpdate` cho cả `Booking` và `Showtime` để chống race condition khi 2 request cùng hủy 1 vé. Đã kiểm chứng bằng test đa luồng `cancelBookingFlowAndConcurrentDoubleCancel` (đúng 1 luồng `200`, 1 luồng `409`, ghế chỉ cộng 1 lần). |
| 4 | Viết test JUnit 5 đa luồng mà không làm hỏng dữ liệu mẫu của `TuKiemTraTest` và `Phase1VerificationTest`. | Gợi ý đặt `@Transactional` trên method test để tự rollback sau khi test xong. | **Bỏ `@Transactional` trên test đa luồng và sửa** thành tự chèn suất chiếu tạm bằng `JdbcTemplate` rồi dọn sạch trong `finally`, vì `@Transactional` ở luồng test khiến các worker thread không nhìn thấy dữ liệu chưa commit và che lấp hành vi rollback thật của `BookingService`. Đã kiểm chứng bằng `./gradlew.bat test` chạy xanh toàn bộ cả 3 lớp test. |
