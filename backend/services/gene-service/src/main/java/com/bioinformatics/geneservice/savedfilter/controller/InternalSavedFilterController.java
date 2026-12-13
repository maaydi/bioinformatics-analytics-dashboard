package com.bioinformatics.geneservice.savedfilter.controller;

import com.bioinformatics.common.config.security.ServiceTokenAuthenticationToken;
import com.bioinformatics.gene.model.v1.SavedFilter;
import com.bioinformatics.geneservice.savedfilter.service.SavedFilterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal (service-to-service) controller for saved-filter reads.
 *
 * <p>Implements the provider side of ARCH-002 task 3.7 (F7). import-service calls
 * {@code GET /internal/v1/saved-filters/{id}} with a service token
 * ({@code type=service}, {@code aud=gene-service}, {@code scope=catalog:read}) whose
 * RFC 8693 {@code act.sub} claim carries the initiating admin's user id. This replaces the
 * legacy forged {@code X-User-*} header call to the public endpoint.
 *
 * <p>Authentication and scope enforcement are handled by the {@code /internal/**} security
 * chain (see {@code SecurityConfig#internalSecurityFilterChain}); this controller only
 * resolves the actor and enforces ownership:
 * <ul>
 *   <li>404 when the filter does not exist</li>
 *   <li>403 when the filter owner does not match {@code act.sub} (a missing actor fails closed)</li>
 *   <li>200 + {@link SavedFilter} when the owner matches</li>
 * </ul>
 *
 * <p>The actor is read directly from the {@link ServiceTokenAuthenticationToken} in the
 * security context because the {@code @CurrentUser} resolver only understands user tokens.
 */
@RestController
@RequestMapping("/internal/v1/saved-filters")
@RequiredArgsConstructor
@Slf4j
public class InternalSavedFilterController {

    private final SavedFilterService service;

    /**
     * Retrieves a single saved filter by identifier for the acting user.
     *
     * @param id persisted filter identifier
     * @return the saved filter DTO when the acting user owns it, 404 when absent, 403 otherwise
     */
    @GetMapping("/{id}")
    public ResponseEntity<SavedFilter> getSavedFilterById(@PathVariable Long id) {
        var actorSub = resolveActorSub();
        log.info("[GENE][FILTER] Internal saved-filter load id={} actor={}", id, actorSub);
        return ResponseEntity.ok(service.getSavedFilterByIdForActor(id, actorSub));
    }

    /**
     * Extracts the RFC 8693 actor subject from the current service-token authentication.
     *
     * @return the originating user id, or {@code null} when the principal is not a service
     *         token or carries no {@code act.sub} claim (treated as a denial by the service)
     */
    private String resolveActorSub() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof ServiceTokenAuthenticationToken token) {
            return token.getActorSub();
        }
        return null;
    }
}