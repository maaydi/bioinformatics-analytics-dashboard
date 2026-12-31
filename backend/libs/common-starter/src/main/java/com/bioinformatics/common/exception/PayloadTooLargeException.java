package com.bioinformatics.common.exception;

/**
 * Thrown when a request exceeds a limit of the API, such as the size of a body or the number of items in a chunk.
 * Mapped to HTTP 413 Payload Too Large by {@link GlobalExceptionHandler}.
 *
 * @see GlobalExceptionHandler#handlePayloadTooLarge(PayloadTooLargeException)
 */
public class PayloadTooLargeException extends RuntimeException {
    /**
     * Constructs an exception with the provided message.
     *
     * @param message description of the size violation (e.g., file size and limit)
     */
    public PayloadTooLargeException(String message) {
        super(message);
    }
}
