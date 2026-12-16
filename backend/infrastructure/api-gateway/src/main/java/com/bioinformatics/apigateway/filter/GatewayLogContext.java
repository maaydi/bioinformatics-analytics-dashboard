package com.bioinformatics.apigateway.filter;

import com.bioinformatics.shared.models.observability.CorrelationId;
import io.micrometer.context.integration.Slf4jThreadLocalAccessor;
import reactor.util.context.Context;

import java.util.HashMap;
import java.util.Map;

public final class GatewayLogContext extends Slf4jThreadLocalAccessor {
    private static final String USER_ID = "userId";
    private static final String ACTOR = "actor";
    private static final String SERVICE_ID = "serviceId";

    public GatewayLogContext() {
        super(CorrelationId.MDC_KEY, USER_ID, ACTOR, SERVICE_ID);
    }

    static Context withIngress(Context context, String id, String serviceId) {
        return context.put(KEY, Map.of(CorrelationId.MDC_KEY, id, SERVICE_ID, serviceId));
    }

    static Context withIdentity(Context context, String userId, String actor) {
        var fields = new HashMap<>(context.<Map<String, String>>getOrDefault(KEY, Map.of()));
        if (userId != null && !userId.isBlank()) {
            fields.put(USER_ID, userId);
        }
        if (actor != null && !actor.isBlank()) {
            fields.put(ACTOR, actor);
        }
        return context.put(KEY, Map.copyOf(fields));
    }
}
