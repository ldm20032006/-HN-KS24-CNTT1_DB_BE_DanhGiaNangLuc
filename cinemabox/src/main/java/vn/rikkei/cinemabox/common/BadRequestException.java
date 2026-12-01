package vn.rikkei.cinemabox.common;

// Ném ra khi tham số hoặc dữ liệu đầu vào không hợp lệ.
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
