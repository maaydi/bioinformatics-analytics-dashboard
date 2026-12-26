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
- **Caching:** list, search, and detail results stay in Redis for 6 hours (`geneList`, `geneSearch`, `geneDetail`, and the `*-kb` variants). After an import, [CatalogCacheEvictionConsumer](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/service/CatalogCacheEvictionConsumer.java) receives `protein.events.imported` and clears the first three. The `*-kb` caches hold UniProt results and are kept.
- **Internal API:** saved-filter lookup for import, row count for export. See [service-to-service calls](../architecture/security.md#service-to-service-calls).

## Code map

| Package | Contents |
|---|---|
| `controller` | Gene and autocomplete endpoints, internal export count |
| `providers/dispatcher` | Provider selection |
| `providers/postgres`, `providers/uniprotkb` | The two implementations of search and suggestions |
| `savedfilter` | Saved filters: controllers, service, entity |
| `catalog` | JPA entities, repositories, search specification. Also `ProteinMergeService` and the outbox, added by ARCH-002 and not called yet |

## Where to change and test

| Change | Entry point | Test |
|---|---|---|
| Endpoint or response | [GeneController](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/controller/GeneController.java) | [GeneControllerIntegrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/gene/GeneControllerIntegrationTest.java) |
| Search criteria | [GeneSearchRequest](../../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/GeneSearchRequest.java), [local specification](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/catalog/specification/GeneSpecification.java), [UniProt specification](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/providers/uniprotkb/gene/specification/GeneSpecification.java) | [PostgresGeneServiceTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/gene/service/PostgresGeneServiceTest.java), [PostgresGeneSearchIntegrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/gene/service/PostgresGeneSearchIntegrationTest.java) |
| Autocomplete field | [Local suggestions](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/providers/postgres/suggest/), [UniProt suggestions](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/providers/uniprotkb/suggest/) | [Local tests](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/providers/postgres/suggest/), [UniProt tests](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/providers/uniprotkb/suggest/) |
| Saved filters | [SavedFilterService](../../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/savedfilter/service/SavedFilterService.java) | [Saved-filter tests](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/savedfilter/) |
| Schema | New file in the [migrations folder](../../backend/services/gene-service/src/main/resources/migration/) | [FreshDatabaseMigrationTest](../../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/migration/FreshDatabaseMigrationTest.java) |
