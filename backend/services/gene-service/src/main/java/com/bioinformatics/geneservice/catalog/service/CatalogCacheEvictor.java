package com.bioinformatics.geneservice.catalog.service;

import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Clears the cached list, search, and detail results of the local catalog.
 *
 * <p>The {@code *-kb} caches hold UniProt results, which an import does not change.
 */
@Component
@RequiredArgsConstructor
public class CatalogCacheEvictor {

    static final List<String> CACHE_NAMES = List.of("geneList", "geneSearch", "geneDetail");

    // Both Redis managers use the same keys, so the primary one also clears geneDetail.
    private final CacheManager cacheManager;

    public void evictAll() {
        CACHE_NAMES.forEach(name -> Optional.ofNullable(cacheManager.getCache(name)).ifPresent(Cache::invalidate));
    }
}
