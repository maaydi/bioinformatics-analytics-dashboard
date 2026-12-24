package com.bioinformatics.importservice.client;

import com.bioinformatics.common.config.security.ServiceTokenRequestInterceptor;
import com.bioinformatics.gene.model.v1.SavedFilter;
import com.bioinformatics.gene.model.v1.SavedFilterClient;
import com.bioinformatics.shared.models.security.UserPrincipal;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;


/**
 * Resolves a saved filter by id through the gene-service internal API.
 *
 * <p>The {@link SavedFilterClient} Feign call targets
 * {@code GET /internal/v1/saved-filters/{id}} and is authenticated with a
 * service token whose RFC 8693 {@code act.sub} claim carries the initiating
 * user's id (attached by the common-starter {@code ServiceTokenRequestInterceptor}).
 * gene-service enforces ownership against that actor claim.
 *
 * <p>The interceptor reads the principal from the security context on request threads.
 * Batch lookups use the authenticated initiator persisted with the job instead.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SavedFilterService {
    private final SavedFilterClient client;

    public Optional<SavedFilter> getSavedFilterById(Long id, UserPrincipal user) {
        return fetch(id, user.id());
    }

    public Optional<SavedFilter> getSavedFilterForImportJob(long id, String initiatorId) {
        return ServiceTokenRequestInterceptor.withActor(initiatorId, () -> fetch(id, initiatorId));
    }

    private Optional<SavedFilter> fetch(Long id, String actorId) {
        log.debug("[IMPORT] Fetching saved filter id={} for actor={}", id, actorId);
        try {
            return Optional.ofNullable(client.getSavedFilterById(id));
        } catch (FeignException.NotFound e) {
            return Optional.empty();
        }
    }
}