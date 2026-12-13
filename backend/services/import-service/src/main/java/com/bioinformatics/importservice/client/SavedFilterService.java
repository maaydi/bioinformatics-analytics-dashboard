package com.bioinformatics.importservice.client;

import com.bioinformatics.gene.model.v1.SavedFilter;
import com.bioinformatics.gene.model.v1.SavedFilterClient;
import com.bioinformatics.shared.models.security.UserPrincipal;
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
 * <p>The {@link UserPrincipal} argument is retained so the interceptor can read
 * the current user from the security context and populate {@code act.sub}; it is
 * not sent as a forged header.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SavedFilterService {
    private final SavedFilterClient client;

    public Optional<SavedFilter> getSavedFilterById(Long id, UserPrincipal user) {
        log.debug("[IMPORT] Fetching saved filter id={} for actor={}", id, user.id());
        var filter = client.getSavedFilterById(id);
        return filter != null ? Optional.of(filter) : Optional.empty();
    }
}