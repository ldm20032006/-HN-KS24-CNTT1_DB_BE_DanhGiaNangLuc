package vn.rikkei.cinemabox.common;

// Ném ra khi không tìm thấy bản ghi
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
