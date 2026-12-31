package com.bioinformatics.common.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.mock.http.MockHttpInputMessage;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void shouldTreatBrokenPipeAsClientAbort() {
        var exception = new HttpMessageNotWritableException(
                "Could not write JSON",
                new IOException("Broken pipe")
        );

        ResponseEntity<ErrorResponse> response = handler.handleUnexpected(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void shouldTreatLocalizedBrokenPipeAsClientAbort() {
        var exception = new HttpMessageNotWritableException(
                "Could not write JSON",
                new IOException("Relais brisé (pipe)")
        );

        ResponseEntity<ErrorResponse> response = handler.handleUnexpected(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void shouldHideParserDetailsOfAnUnreadableBody() {
        var response = handler.handleUnreadableBody(unreadable(new IOException("Unexpected character in secret-value")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Request body is missing or malformed");
    }

    @Test
    void shouldFindATooLargeBodyBehindTheParserException() {
        var response = handler.handleUnreadableBody(
                unreadable(new IOException("wrapped by the parser", new PayloadTooLargeException("Too large"))));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Too large");
    }

    private static HttpMessageNotReadableException unreadable(Throwable cause) {
        return new HttpMessageNotReadableException("JSON parse error", cause, new MockHttpInputMessage(new byte[0]));
    }

    @Test
    void shouldReturnInternalServerErrorForUnexpectedExceptions() {
        var exception = new IllegalStateException("Unexpected failure");

        ResponseEntity<ErrorResponse> response = handler.handleUnexpected(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(response.getBody().error()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase());
        assertThat(response.getBody().message()).isEqualTo("An unexpected error occurred. Please contact support.");
        assertThat(response.getBody().timestamp()).isNotNull();
    }
}

