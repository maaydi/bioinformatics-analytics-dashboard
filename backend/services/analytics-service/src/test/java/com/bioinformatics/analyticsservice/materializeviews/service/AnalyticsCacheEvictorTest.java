package com.bioinformatics.analyticsservice.materializeviews.service;

import com.bioinformatics.analyticsservice.providers.postgres.service.PostgresAnalyticsService;
import com.bioinformatics.analyticsservice.providers.postgres.service.PostgresFilteredAnalyticsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class AnalyticsCacheEvictorTest {

    @Test
    void clearsTheAnalyticsCachesOnly() {
        var manager = new ConcurrentMapCacheManager();
        AnalyticsCacheEvictor.CACHE_NAMES.forEach(name -> manager.getCache(name).put("key", "old"));
        manager.getCache("savedFilters").put("key", "kept");

        evictor(manager).evictAll();

        assertThat(AnalyticsCacheEvictor.CACHE_NAMES).allSatisfy(name ->
                assertThat(manager.getCache(name).get("key")).isNull());
        assertThat(manager.getCache("savedFilters").get("key")).isNotNull();
    }

    @Test
    void coversEveryCacheUsedByTheAnalyticsServices() {
        var used = Stream.of(PostgresAnalyticsService.class, PostgresFilteredAnalyticsService.class)
                .flatMap(type -> Arrays.stream(type.getDeclaredMethods()))
                .filter(method -> method.isAnnotationPresent(Cacheable.class))
                .flatMap(method -> Arrays.stream(method.getAnnotation(Cacheable.class).value()))
                .toList();

        assertThat(AnalyticsCacheEvictor.CACHE_NAMES).containsExactlyInAnyOrderElementsOf(used);
    }

    @Test
    void doesNothingWhenCachingIsDisabled() {
        var evictor = new AnalyticsCacheEvictor(new StaticListableBeanFactory().getBeanProvider(CacheManager.class));

        assertThatCode(evictor::evictAll).doesNotThrowAnyException();
    }

    private static AnalyticsCacheEvictor evictor(CacheManager manager) {
        var beans = new StaticListableBeanFactory();
        beans.addBean("cacheManager", manager);
        return new AnalyticsCacheEvictor(beans.getBeanProvider(CacheManager.class));
    }
}
