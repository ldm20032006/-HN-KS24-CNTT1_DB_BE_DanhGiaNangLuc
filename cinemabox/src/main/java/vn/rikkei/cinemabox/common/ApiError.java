package vn.rikkei.cinemabox.common;

import java.time.LocalDateTime;
import java.util.List;


public record ApiError(
        int status,
        String error,
        String message,
        String path,
        LocalDateTime timestamp,
        List<FieldViolation> details) {

    public record FieldViolation(String field, String message) {
    }

    public static ApiError of(int status, String error, String message, String path, List<FieldViolation> details) {
        return new ApiError(status, error, message, path, LocalDateTime.now(), details == null ? List.of() : details);
    }
}
