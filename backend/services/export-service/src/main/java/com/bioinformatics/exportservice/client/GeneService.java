package com.bioinformatics.exportservice.client;

import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.shared.models.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import static com.bioinformatics.common.config.security.ServiceTokenRequestInterceptor.withActor;

/**
 * Adapter for the internal gene count used by export jobs.
 *
 * <p>The job initiator is carried in the service token's actor claim. The data provider
 * remains a separate request header for routing.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GeneService {
    private final GeneServiceClient client;

    /**
     * Counts the number of genes matching the supplied filter for the current user.
     *
     * @param request gene search criteria to evaluate
     * @param user    persisted initiator and provider context
     * @return number of matching genes
     */
    public long count(GeneSearchRequest request, UserPrincipal user) {
        log.debug("[EXPORT][GENE_CLIENT] Counting matching genes for userId={} provider={} request={}",
                user.id(), user.dataProvider(), request);

        long total = withActor(user.id(), () -> client.countRequestRecords(request, user.dataProvider()));

        log.info("[EXPORT][GENE_CLIENT] Gene count resolved for userId={} provider={} total={}",
                user.id(), user.dataProvider(), total);
        return total;
    }
}
