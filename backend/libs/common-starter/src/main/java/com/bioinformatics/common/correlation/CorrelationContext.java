package com.bioinformatics.common.correlation;

import com.bioinformatics.shared.models.observability.CorrelationId;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;

@Slf4j
public final class CorrelationContext {
    public static final String HEADER = CorrelationId.HEADER;
    public static final String MDC_KEY = CorrelationId.MDC_KEY;

    private CorrelationContext() {
    }

    public static String normalize(String value) {
        if (CorrelationId.isValid(value)) {
            return value;
        }
        if (value != null) {
            log.warn("Replacing invalid correlation ID (length={})", value.length());
        }
        return CorrelationId.generate();
    }

    public static String currentOrNew() {
        return normalize(MDC.get(MDC_KEY));
    }

    public static Scope open(String value) {
        var previous = MDC.get(MDC_KEY);
        MDC.put(MDC_KEY, normalize(value));
        return () -> {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        };
    }

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
