# Analytics service

[Developer home](../README.md) | [HTTP API](../api-contract.md#2-analytics-endpoints) | [Events](../event-catalog.md) | [Known gaps](../known-gaps.md)

**Does:** dashboard KPIs and charts, filtered analytics, and comparison of two filter sets, on local catalog data only.

**Owns:** six materialized views and a refresh log in the `analytics` schema. The views read the gene-owned `public` catalog, so gene migrations must run first.

## How it works

| Endpoints | Source |
|---|---|
| `GET /api/analytics/*` (dashboard) | Materialized views |
| `POST /api/analytics/filters/*` | Live queries on the catalog |

Both are cached in Redis for 6 hours. The caches are cleared after each refresh.

**Refresh.** [ViewRefreshConsumer](../../backend/services/analytics-service/src/main/java/com/bioinformatics/analyticsservice/materializeviews/service/ViewRefreshConsumer.java) receives `protein.events.imported`, ignores job IDs already processed in the last 24 hours, and refreshes the views one by one. Each view gets 3 attempts, and each result goes to `analytics.materialized_view_refresh_log`. Then [AnalyticsCacheEvictor](../../backend/services/analytics-service/src/main/java/com/bioinformatics/analyticsservice/materializeviews/service/AnalyticsCacheEvictor.java) clears the caches; add a new cache name there.

If a view still fails, the event is not acknowledged. Kafka delivers it again after 60 seconds (`APP_VIEW_REFRESH_REDELIVERY_INTERVAL_MS`), and all views are refreshed again, until every view succeeds. Keep that interval well below 5 minutes, the time after which Kafka considers the consumer dead.

## Why are the numbers stale?

Check in this order:

1. **Import:** did the job reach `COMPLETED`?
2. **Refresh:** look up the job in the log.

   ```sql
   SELECT * FROM analytics.materialized_view_refresh_log WHERE job_identifier = '<job id>';
   ```

   No rows means the event was not published or not consumed: check the import and analytics logs. A failed row names the view. While it keeps failing, each retry adds six rows.
3. **Cache:** look for `Analytics caches cleared` in the analytics log, after the refresh. A request that reads a lagging replica just after that can still cache old numbers, for up to 6 hours.

## Code map

| Package | Contents |
|---|---|
| `controller` | Dashboard and filtered endpoints |
| `providers/postgres` | Queries behind both |
| `materializeviews` | Kafka consumer, refresh, deduplication, alerts |
| `models` | Response types |

## Where to change and test

| Change | Entry point | Test |
|---|---|---|
| Dashboard metric | New [migration](../../backend/services/analytics-service/src/main/resources/db/migration/) for the view, then [AnalyticsController](../../backend/services/analytics-service/src/main/java/com/bioinformatics/analyticsservice/controller/AnalyticsController.java) | [AnalyticsControllerIntegrationTest](../../backend/services/analytics-service/src/test/java/com/bioinformatics/analyticsservice/controller/AnalyticsControllerIntegrationTest.java) |
| Filtered or compare metric | [PostgresFilteredAnalyticsService](../../backend/services/analytics-service/src/main/java/com/bioinformatics/analyticsservice/providers/postgres/service/PostgresFilteredAnalyticsService.java) | [FilteredAnalyticsControllerIntegrationTest](../../backend/services/analytics-service/src/test/java/com/bioinformatics/analyticsservice/controller/FilteredAnalyticsControllerIntegrationTest.java) |
| Refresh | [MaterializedViewRefreshService](../../backend/services/analytics-service/src/main/java/com/bioinformatics/analyticsservice/materializeviews/service/MaterializedViewRefreshService.java) | [ViewRefreshConsumerTest](../../backend/services/analytics-service/src/test/java/com/bioinformatics/analyticsservice/materializeviews/service/ViewRefreshConsumerTest.java), [ViewRefreshTransportTest](../../backend/services/analytics-service/src/test/java/com/bioinformatics/analyticsservice/materializeviews/service/ViewRefreshTransportTest.java) |
