package cl.utem.banking.transfer.exception;

import org.springframework.http.HttpStatus;

public class BusinessRejectionException extends RuntimeException {
    private final HttpStatus status;

    public BusinessRejectionException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}