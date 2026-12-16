package com.bioinformatics.shared.models.observability;

import java.util.UUID;
import java.util.regex.Pattern;

public final class CorrelationId {
    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._:-]{1,100}");

    private CorrelationId() {
    }

    public static boolean isValid(String value) {
        return value != null && VALID_ID.matcher(value).matches();
    }

    public static String generate() {
        return UUID.randomUUID().toString();
    }
}
