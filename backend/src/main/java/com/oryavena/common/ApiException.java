package com.oryavena.common;

import org.springframework.http.HttpStatus;

/** Every failure carries a machine code and the next action the user can take. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final String nextAction;

    public ApiException(HttpStatus status, String code, String message, String nextAction) {
        super(message);
        this.status = status;
        this.code = code;
        this.nextAction = nextAction;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public String nextAction() { return nextAction; }

    public static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message, "Correct the details and try again.");
    }
    public static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", message, "Sign in again.");
    }
    public static ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not have access to this.",
                "Ask the owner or your administrator for access.");
    }
    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " was not found.",
                "Go back and refresh the list.");
    }
    public static ApiException conflict(String code, String message, String nextAction) {
        return new ApiException(HttpStatus.CONFLICT, code, message, nextAction);
    }
}
