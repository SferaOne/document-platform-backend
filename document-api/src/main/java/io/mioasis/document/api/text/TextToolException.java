package io.mioasis.document.api.text;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
public final class TextToolException extends RuntimeException {
    private final String code;

    public TextToolException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() { return code; }
}
