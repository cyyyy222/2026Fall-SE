package lab5;

import java.util.LinkedHashMap;
import java.util.Map;

final class ApiException extends Exception {
    private static final long serialVersionUID = 1L;

    final int status;
    final String code;
    final String message;
    final Map<String, String> headers = new LinkedHashMap<>();

    ApiException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.message = message;
    }

    static ApiException invalid(String message) {
        return new ApiException(422, "INVALID_REQUEST", message);
    }

    static ApiException forbidden(String message) {
        return new ApiException(403, "FORBIDDEN", message);
    }
}
