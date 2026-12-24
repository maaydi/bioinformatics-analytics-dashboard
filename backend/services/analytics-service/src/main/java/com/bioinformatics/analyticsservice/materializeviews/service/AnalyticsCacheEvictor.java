package com.bioinformatics.analyticsservice.materializeviews.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Clears every cached analytics result, so the next request reads the refreshed data.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AnalyticsCacheEvictor {

    /**
     * Listed by name, because {@link CacheManager#getCacheNames()} only knows the caches used since the service started.
     */
    static final List<String> CACHE_NAMES = List.of(
            "dashboardKpis", "lengthHistogram", "byOrganism", "reviewedRatio", "evidenceLevels", "keywordFrequency",
            "filtered-dashboardKpis", "filtered-lengthHistogram", "filtered-byOrganism", "filtered-reviewedRatio",
            "filtered-evidenceLevels", "filtered-keywordFrequency", "filtered-proteinLengthWeightCount",
            "filtered-compareAnalytics");

    // Absent when common.cache.enabled is false. Both Redis managers use the same keys, so one of them is enough.
    private final ObjectProvider<CacheManager> cacheManager;

    public void evictAll() {
        cacheManager.ifAvailable(manager -> {
            CACHE_NAMES.forEach(name -> Optional.ofNullable(manager.getCache(name)).ifPresent(Cache::invalidate));
            log.info("[VIEW_REFRESH] Analytics caches cleared - cacheCount={}", CACHE_NAMES.size());
        });
    }
}
