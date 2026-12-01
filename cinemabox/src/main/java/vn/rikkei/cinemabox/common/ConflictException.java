package vn.rikkei.cinemabox.common;

// Ném ra khi dữ liệu xung đột nghiệp vụ (trùng email, hết ghế, ...).
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
