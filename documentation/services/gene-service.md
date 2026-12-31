# Gene service

[Developer home](../README.md) | [HTTP API](../api-contract.md#1-gene--protein-endpoints) | [Domain model](../domain-model.md) | [Known gaps](../known-gaps.md)

**Does:** protein search, detail, count, autocomplete, and saved filters.

**Owns:** the `public` schema (catalog and saved filters). Import, export, and analytics also use the catalog tables, so check them before changing the schema.

## How it works

Every read goes through a dispatcher that picks a provider from the `X-Data-Provider` header:

| Header value | Reads from |
|---|---|
| `postgres` (default when absent) | Local catalog, through JPA specifications |
| `uniprotKb` | Live UniProt REST API; no catalog rows are written |

An unknown value returns `400`. A new search field needs support in both providers. In the local one, filter on a collection such as features with `EXISTS`, not with a join, which returns a protein once per match. Export and analytics use a copy of the local specification in common-starter: change both.

- **Feature types:** both providers accept catalog codes (`MOD_RES`) and names of the UniProt search page (`Modified residue [FT]`), so a saved filter works in both. The local one translates them with [FeatureTypeCodes](../../backend/libs/common-starter/src/main/java/com/bioinformatics/common/uniprot/FeatureTypeCodes.java).
- **Autocomplete:** one class per field and provider. Returns up to 10 values.
- **Caching:** list, search, and detail results stay in Redis for 6 hours (`geneList`, `geneSearch`, `geneDetail`, and the `*-kb` variants). After an import, [CatalogCacheEvictionConsumer](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/CatalogCacheEvictionConsumer.java) receives `protein.events.imported` and clears the first three. The completion call of the internal ingestion API clears the same ones. The `*-kb` caches hold UniProt results and are kept.
- **Internal API:** saved-filter lookup for import, row count for export. Also chunk ingestion with its [completion call](#completing-an-ingestion), single entry, search, and [statistics](#catalog-statistics) for ARCH-002, which no service calls yet. These reads always use the local catalog and skip the cache. See [service-to-service calls](../architecture/security.md#service-to-service-calls).

## Completing an ingestion

After the last chunk, the caller sends `POST /internal/v1/protein-ingestions/{ingestionId}/completion`. [ProteinIngestionCompletionService](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/ProteinIngestionCompletionService.java) saves the status and the completion event together, then clears the catalog caches.

| Situation | Result |
|---|---|
| The call is repeated | `200` with the same counters and time. No second event, but the caches are cleared again |
| No chunk was ever sent for this ID | `404` |
| Redis is not available | `503`. The ingestion is completed and the event is saved. Repeat the call to clear the caches |
| A chunk arrives after the completion | `409`, and nothing of the chunk is stored |

## Catalog statistics

`POST /internal/v1/protein-entries/statistics` returns the aggregates of the analytics pages: KPIs, length histogram, organisms, reviewed ratio, evidence levels, keywords, length-weight pairs, and the compare block. The body has `criteria`, the same filters as the search, and `organismLimit` and `keywordLimit`. Empty criteria cover the whole catalog. [ProteinStatisticsService](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/ProteinStatisticsService.java) computes them.

- **One snapshot:** all results come from one `REPEATABLE READ` transaction. `generatedAt` is the start of that transaction.
- **Primary database:** the call does not use the replica, because a replica can lag behind a completed ingestion. PostgreSQL still refuses writes in this transaction.
- **Same values as the legacy views:** the values follow `analytics.mv_*`: averages are rounded half away from zero, and `rangeMax` of a histogram bucket is inclusive. Ties in the organism and keyword lists are ordered by name.
- **Length-weight pairs:** a protein without a molecular weight is left out.
- **No cache, no UniProt:** every call reads the local catalog.

## Outbox relay

[CatalogOutboxRelay](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/CatalogOutboxRelay.java) sends the rows of `catalog_outbox` to Kafka. The settings are under `catalog.outbox` in [gene-service.yml](../../backend-config/gene-service.yml).

| Situation | What happens |
|---|---|
| Kafka accepts the event | `published_at` is set. The row is deleted after 7 days |
| Kafka, the topic, or the access rights are not available | The relay waits, up to 1 minute at a time. The rows stay as they are |
| The event itself is refused, for example because it is too large | The row is tried again later. After 10 attempts, `failed_at` is set and an error is logged |
| Several instances run | Each one takes other rows. An event waits until the older events of the same protein are sent |

A row with `failed_at` is never sent or deleted automatically. `last_error` has the reason. To send it again, clear `failed_at` and set `attempts` to 0, but only if no newer event of the same protein was published: the topic keeps the last event it receives.

## Catalog metrics

[CatalogMetrics](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/CatalogMetrics.java) registers these Micrometer meters. Read one with an authenticated `GET /actuator/metrics/{name}`. No Prometheus registry is configured yet: alerts are task 9.6 of [ARCH-002](../implementation/ARCH-002/plan.md).

| Name | Type | Tags | Meaning |
|---|---|---|---|
| `catalog.outbox.backlog` | Gauge | | Rows waiting to be published, retries included |
| `catalog.outbox.oldest.age` | Gauge, seconds | | Age of the oldest of these rows. 0 without a backlog |
| `catalog.outbox.poison` | Gauge | | Rows with `failed_at`, which need [someone to handle them](#outbox-relay) |
| `catalog.outbox.published` | Counter | `topic` | Rows acknowledged by Kafka |
| `catalog.outbox.publish.delay` | Timer | `topic` | From the event to the acknowledgement. AC-5 asks for a p95 of 5 s at most |
| `catalog.outbox.publish.failures` | Counter | `topic`, `outcome` | Rows refused because of their content: `retry` or `poison` |
| `catalog.outbox.relay.pauses` | Counter | | Times the relay waited because Kafka or the database was unavailable |
| `catalog.merge.entries` | Counter | `source_type`, `outcome` | Chunk items: `created`, `updated`, `unchanged`, `stale`, `rejected` |

- **Gauges:** [CatalogOutboxMonitor](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/CatalogOutboxMonitor.java) reads the table every `catalog.outbox.metrics-interval` (15 s), on every instance, also where the relay is disabled. Between two reads the values do not change. While the database cannot be read, they have no value (`NaN`).
- **Counters:** they count committed work. A chunk or a relay batch that is rolled back is not counted, its retry is.

## Code map

| Package | Contents |
|---|---|
| `controller` | Gene and autocomplete endpoints, internal export count |
| `providers/dispatcher` | Provider selection |
| `providers/postgres`, `providers/uniprotkb` | The two implementations of search and suggestions |
| `savedfilter` | Saved filters: controllers, service, entity |
| `catalog` | JPA entities, repositories, search specification. Also chunk ingestion and the outbox relay, added by ARCH-002 |
| `catalog/web` | Internal catalog endpoints |

## Where to change and test

| Change | Entry point | Test |
|---|---|---|
| Endpoint or response | [GeneController](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/controller/GeneController.java) | [GeneControllerIntegrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/gene/GeneControllerIntegrationTest.java) |
| Internal catalog endpoint | [catalog/web](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/web/) | [InternalCatalogApiTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/catalog/web/InternalCatalogApiTest.java) |
| Catalog statistics | [ProteinStatisticsRepository](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/repository/ProteinStatisticsRepository.java) | [ProteinStatisticsServiceIntegrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/catalog/service/ProteinStatisticsServiceIntegrationTest.java) |
| Outbox relay | [CatalogOutboxRelay](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/CatalogOutboxRelay.java) | [CatalogOutboxRelayIntegrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/catalog/service/CatalogOutboxRelayIntegrationTest.java) |
| Catalog metrics | [CatalogMetrics](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/CatalogMetrics.java) | [CatalogMetricsTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/catalog/service/CatalogMetricsTest.java), [CatalogOutboxRelayIntegrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/catalog/service/CatalogOutboxRelayIntegrationTest.java) |
| Search criteria | [GeneSearchRequest](../../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/GeneSearchRequest.java), [local specification](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/specification/GeneSpecification.java), [UniProt specification](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/providers/uniprotkb/gene/specification/GeneSpecification.java) | [PostgresGeneServiceTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/gene/service/PostgresGeneServiceTest.java), [PostgresGeneSearchIntegrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/gene/service/PostgresGeneSearchIntegrationTest.java) |
| Autocomplete field | [Local suggestions](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/providers/postgres/suggest/), [UniProt suggestions](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/providers/uniprotkb/suggest/) | [Local tests](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/providers/postgres/suggest/), [UniProt tests](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/providers/uniprotkb/suggest/) |
| Saved filters | [SavedFilterService](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/savedfilter/service/SavedFilterService.java) | [Saved-filter tests](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/savedfilter/) |
| Schema | New file in the [migrations folder](../../backend/services/gene-service/src/main/resources/migration/) | [FreshDatabaseMigrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/migration/FreshDatabaseMigrationTest.java) |
