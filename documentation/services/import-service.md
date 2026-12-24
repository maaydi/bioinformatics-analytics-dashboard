# Import service

[Developer home](../README.md) | [HTTP API](../api-contract.md#3-import-admin-endpoints) | [Validation](../validation-rules.md#import-request-rules) | [Known gaps](../known-gaps.md)

**Does:** runs Spring Batch jobs that load UniProt data into the local catalog. ADMIN only.

**Owns:** job records in `import_batch`. It also **writes the gene-owned `public` catalog directly**; ARCH-002 will replace that with a gene-service API.

## Import inputs

| Input | How it is read | State |
|---|---|---|
| `.dat` upload | UniProt flat file. A record runs from `ID` to `//`, with one handler per two-letter tag (`AC`, `GN`, `FT`...) | Works |
| Saved filter (remote) | Filter fetched from gene-service, then matching entries read from the UniProt API | Works |

## How a job runs

1. The service answers `409` if an import is already running. Otherwise it stores the upload under a generated name, starts the job in the background, and answers `202`.
2. [ImportJobConfig](../../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/ImportJobConfig.java) routes to the file step or the remote step.
3. Each chunk (250 entries by default, `APP_BATCH_CHUNK_SIZE`) is parsed, linked to keywords and GO terms, and saved.
4. When the job ends, listeners update its status, clear this service's caches, and publish `protein.events.imported` if it completed.

**Good to know**

- **Existing proteins are skipped, not updated.** Importing a newer UniProt release does not refresh proteins already in the catalog. The import page says so, and the job history shows how many entries were skipped: `skipped_existing` for known accessions (also when a file repeats one), `skipped_invalid` for malformed or rejected entries. Both are set when the job ends.
- **GO terms are the same for file and remote imports.** A `DR   GO;` line becomes a row in `go_term` and a link in `protein_go_term`, with the evidence code (for example `IEA`) in `protein_go_term.evidence_code`. It is not stored as a cross-reference. The gene API returns the code as `evidenceCode`, and the protein page shows it.
- **Names, organism, and features are the same for file and remote imports.** Feature types are the codes of the UniProt text format, such as `MOD_RES`; [FeatureTypeCodes](../../backend/libs/common-starter/src/main/java/com/bioinformatics/common/uniprot/FeatureTypeCodes.java) translates the names of the UniProt API. An unknown position is stored as empty. Some other fields still differ, see [GAP-27](../known-gaps.md#gap-27).
- **Text that wraps is parsed per entry.** The handlers for `DE`, `GN`, `OS`, `KW`, and `FT` only collect lines. The `...Lines` classes in `uniprot/fileloader/processor` read them together when the entry is complete.
- **Known accessions, keywords, and GO terms live in memory.** They are reloaded from the database when a job starts, so a failed import can simply be started again.
- File imports tolerate 1,000 malformed records (`APP_BATCH_SKIP_LIMIT`), then fail. An entry rejected by the database is skipped too and counts toward the same limit. Each write runs in its own transaction, so a rejected entry does not stop the others. The remote step skips nothing.
- **Uploads get a generated name** in the upload folder (`APP_IMPORT_CONFIG_TEMP_DIR`). The original name is kept only for display. The service log links the two.
- **Uploads are deleted once imported.** The file of a failed or interrupted import is kept for its restart, then deleted after 7 days (`APP_IMPORT_CONFIG_CLEANUP_RETENTION`). The check runs once a day (`APP_IMPORT_CONFIG_CLEANUP_INTERVAL`), never while an import is running, and only touches files with a generated name.
- **An unfinished import restarts when the service starts**, if its file is still there. Otherwise the job is marked `FAILED`.

## Code map

| Package | Contents |
|---|---|
| `uniprot/fileloader` | File readers, and tag handlers in `processor/handler` |
| `uniprot/apiloader` | Remote step |
| `resolver` | Accession, keyword, and GO term lookups |
| `writer`, `listener` | Catalog writes, progress, actions after the job |
| `client` | Saved-filter call to gene-service |

The [batch package README](../../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/README.md) covers the job design in more depth.

## Where to change and test

| Change | Entry point | Test |
|---|---|---|
| Endpoints, job start, status | [ImportController](../../backend/services/import-service/src/main/java/com/bioinformatics/importservice/controller/ImportController.java), [ImportService](../../backend/services/import-service/src/main/java/com/bioinformatics/importservice/service/ImportService.java) | [ImportControllerIntegrationTest](../../backend/services/import-service/src/test/java/com/bioinformatics/importservice/controller/ImportControllerIntegrationTest.java) |
| Parsing of a `.dat` tag | [Tag handlers](../../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/fileloader/processor/handler/) | [Handler tests](../../backend/services/import-service/src/test/java/com/bioinformatics/importservice/batch/processor/handlers/) |
| Catalog writes | [ProteinAggregateItemWriter](../../backend/services/import-service/src/main/java/com/bioinformatics/importservice/writer/ProteinAggregateItemWriter.java) | [ProteinAggregateItemWriterTest](../../backend/services/import-service/src/test/java/com/bioinformatics/importservice/batch/writer/ProteinAggregateItemWriterTest.java) |
| Retry after a failure | [ImportLookupReloadListener](../../backend/services/import-service/src/main/java/com/bioinformatics/importservice/listener/ImportLookupReloadListener.java) | [ImportRetryIntegrationTest](../../backend/services/import-service/src/test/java/com/bioinformatics/importservice/batch/ImportRetryIntegrationTest.java) runs the real job |
| Refresh event | [ImportJobRefreshViewsListener](../../backend/services/import-service/src/main/java/com/bioinformatics/importservice/listener/ImportJobRefreshViewsListener.java) | [ImportJobRefreshViewsListenerTest](../../backend/services/import-service/src/test/java/com/bioinformatics/importservice/batch/listener/ImportJobRefreshViewsListenerTest.java) |
