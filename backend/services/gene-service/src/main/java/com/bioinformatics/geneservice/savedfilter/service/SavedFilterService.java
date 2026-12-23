package com.bioinformatics.geneservice.savedfilter.service;

import com.bioinformatics.common.exception.AccessDeniedException;
import com.bioinformatics.common.exception.DuplicateFilterNameException;
import com.bioinformatics.common.exception.ResourceNotFoundException;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.gene.model.v1.SavedFilter;
import com.bioinformatics.geneservice.savedfilter.dto.SavedFilterCreateRequest;
import com.bioinformatics.geneservice.savedfilter.mapper.SavedFilterMapper;
import com.bioinformatics.geneservice.savedfilter.repository.SavedFilterRepository;
import com.bioinformatics.shared.models.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.bioinformatics.shared.models.security.Constants.ADMIN_ROLE;

/**
 * Service layer for persisting and retrieving user-scoped saved gene-search filters.
 *
 * <p>This service is responsible for validating ownership, enforcing uniqueness constraints on filter names,
 * and exposing paginated access to the current user's saved analytical states. The persisted payload is a
 * {@link com.bioinformatics.gene.model.v1.GeneSearchRequest}, allowing a saved filter to be reused as a
 * searchable gene-query snapshot.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SavedFilterService {
    private final SavedFilterRepository repository;
    private final SavedFilterMapper mapper;

    private static boolean isAdmin(String role) {
        return ADMIN_ROLE.equalsIgnoreCase(role);
    }

    /**
     * Loads a saved filter after validating ownership or admin privileges.
     *
     * @param id   unique saved-filter identifier
     * @param user authenticated caller
     * @return the persisted filter DTO
     * @throws ResourceNotFoundException when the filter does not exist
     * @throws AccessDeniedException when the user is not the owner and is not an admin
     */
    public SavedFilter getSavedFilterById(long id, UserPrincipal user) {
        log.debug("[DASHBOARD][FILTER] Fetching saved filter id={} user={}", id, user.id());
        var filter = repository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.forSavedFilter(id));
        if (!filter.getOwner().equals(user.id()) && !user.isAdmin()) {
            log.warn("[DASHBOARD][FILTER] Access denied loading filter id={} user={} owner={}", id, user.id(), filter.getOwner());
            throw new AccessDeniedException("You don't have permission to load this filter");
        }
        return mapper.toDto(filter);
    }

    /**
     * Loads a saved filter for the internal API, enforcing ownership against the
     * RFC 8693 actor subject ({@code act.sub}) carried by the service token.
     *
     * <p>This is the provider-side half of ARCH-002 task 3.7 (F7): import-service calls
     * {@code GET /internal/v1/saved-filters/{id}} with a service token whose {@code act.sub}
     * claim is the initiating admin's user id. The filter is only returned when its owner
     * matches that actor; a missing actor is treated as a denial (fail closed).
     *
     * @param id       unique saved-filter identifier
     * @param actorSub the originating user id from the service token {@code act.sub} claim
     * @return the persisted filter DTO
     * @throws ResourceNotFoundException when the filter does not exist
     * @throws AccessDeniedException when the actor is absent or is not the filter owner
     */
    public SavedFilter getSavedFilterByIdForActor(long id, String actorSub) {
        log.debug("[GENE][FILTER] Internal fetch saved filter id={} actor={}", id, actorSub);
        var filter = repository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.forSavedFilter(id));
        if (actorSub == null || actorSub.isBlank() || !filter.getOwner().equals(actorSub)) {
            log.warn("[GENE][FILTER] Access denied loading filter id={} actor={} owner={}", id, actorSub, filter.getOwner());
            throw new AccessDeniedException("You don't have permission to load this filter");
        }
        return mapper.toDto(filter);
    }

    /**
     * Lists all saved filters owned by the specified user in descending creation order.
     *
     * @param user authenticated user requesting the list
     * @param page zero-based page index
     * @param size page size
     * @return paginated list of saved filters for the owner
     */
    @Cacheable(value = "savedFilters", key = "#user.id")
    public PageResponse<SavedFilter> listForCurrentUser(UserPrincipal user, int page, int size) {
        log.info("[DASHBOARD][FILTER] Retrieving saved filter page={} size={} for user={}", page, size, user.id());
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        var res = repository.findByOwner(user.id(), pageable)
                .map(mapper::toDto);
        return new PageResponse<>(res.getContent(),
                res.getNumber(),
                res.getSize(),
                res.getTotalElements(),
                res.getTotalPages());
    }

    /**
     * Persists a new named gene-search filter for the current user.
     *
     * @param request request payload containing filter name and filter JSON
     * @param owner   authenticated user creating the filter
     * @return persisted filter DTO
     * @throws DuplicateFilterNameException when the same user already has a filter with the same name
     */
    @CacheEvict(value = "savedFilters", key = "#owner.id")
    public SavedFilter create(SavedFilterCreateRequest request, UserPrincipal owner) {
        log.info("[DASHBOARD][FILTER] Save filter requested name={} user={}", request.name(), owner.id());
        try {
            var entity = mapper.toEntity(request, owner.id());
            var res = repository.save(entity);
            log.info("[DASHBOARD][FILTER] Filter saved successfully id={} name={} user={}", res.getId(), request.name(), owner.id());
            return mapper.toDto(res);
        } catch (DataIntegrityViolationException ex) {
            log.warn("[DASHBOARD][FILTER] Duplicate filter name rejected name={} user={}", request.name(), owner.id());
            throw new DuplicateFilterNameException("Duplicated filter name %s".formatted(request.name()), ex);
        } catch (Exception e) {
            log.error("[DASHBOARD][FILTER] Failed to save filter name={} user={} error={}", request.name(), owner.id(), e.getMessage(), e);
            throw new RuntimeException(e);
        }
    }

    /**
     * Deletes a saved filter after validating ownership or admin privileges.
     *
     * @param id saved filter identifier
     * @param user authenticated caller
     * @throws ResourceNotFoundException when the filter does not exist
     * @throws AccessDeniedException when the user is not the owner and is not an admin
     */
    @Transactional
    public void delete(final Long id, final UserPrincipal user) {
        log.info("[DASHBOARD][FILTER] Delete filter requested id={} user={}", id, user.id());
        var filter = repository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.forSavedFilter(id));
        var isOwner = filter.getOwner().equals(user.id());
        if (!isOwner && !user.isAdmin()) {
            log.warn("[DASHBOARD][FILTER] Access denied deleting filter id={} user={} owner={}", id, user.id(), filter.getOwner());
            throw new AccessDeniedException("You don't have permission to delete this filter");
        }
        deleteAndEvict(filter.getId(), filter.getOwner());
    }

    /**
     * Deletes the entity and evicts the user-scoped cache entry.
     *
     * @param filterId saved filter identifier
     * @param owner owner username used to build the cache key
     */
    @CacheEvict(value = "savedFilters", key = "#owner")
    public void deleteAndEvict(Long filterId, String owner) {
        log.info("[DASHBOARD][FILTER] Deleting filter id={} owner={} and evicting cache", filterId, owner);
        try {
            repository.deleteById(filterId);
            log.info("[DASHBOARD][FILTER] Filter deleted successfully id={} owner={}", filterId, owner);
        } catch (Exception e) {
            log.error("[DASHBOARD][FILTER] Failed to delete filter id={} owner={} error={}", filterId, owner, e.getMessage(), e);
            throw new RuntimeException(e);
        }
    }
}