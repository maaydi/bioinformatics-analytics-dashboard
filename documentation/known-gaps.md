# Known gaps

[Developer home](README.md) | [Ticket workflow](constitution.md#ticket-workflow)

Defects and unfinished work found in the current code, ready to be planned. This is the only list: service pages link here.

- **Priority** is a proposal: **P1** wrong data or security, **P2** users see wrong behavior, **P3** cleanup.
- **Evidence:** *run* means reproduced by running the compiled classes, *test* means an existing test asserts it, *code* means found by reading the code. Reproduce *code* items before fixing them.

## Backlog

| ID | Area | Gap | Priority | Evidence | Ticket |
|---|---|---|---|---|---|
| [GAP-18](#gap-18) | Import | A completed import can show less than 100% | P3 | run | Not planned |
| [GAP-19](#gap-19) | Several | More client mistakes return `500` instead of `4xx` | P3 | mixed | Not planned |
| [GAP-21](#gap-21) | Export | An export can start before it is saved | P2 | code | Not planned |
| [GAP-22](#gap-22) | Export | A failed export does not show the real reason | P3 | run | Not planned |
| [GAP-24](#gap-24) | Search | Sorted searches can repeat or miss proteins between pages | P2 | code | Not planned |
| [GAP-27](#gap-27) | Import | File imports store comments and publications less cleanly than remote imports | P2 | run | Not planned |
| [GAP-28](#gap-28) | Search | An unknown feature type is ignored in UniProt mode | P2 | code | Not planned |
| [GAP-29](#gap-29) | Import | Unreviewed proteins have no protein name | P2 | code | Not planned |

**Planning notes**

- Data imported before the phase 1 fixes of [FIX-001](implementation/FIX-001/plan.md) (2026-12-23) can have wrong accessions, keywords, and GO terms. Data imported before phase 6 (2026-12-24) can miss features and have wrong names. Both must be imported again, into an empty catalog, because existing proteins are skipped. No cleanup of old rows is planned.
- [ARCH-002](implementation/ARCH-002/plan.md) will rework import writes (P5) and analytics refresh (P6), and will replace the consumers that refresh the views and clear the caches.

**Workflow.** When you plan a gap, create its [ticket folder](constitution.md#ticket-workflow) and put the ticket ID in the table. When it is fixed, remove the entry here and update the affected pages. Do not reuse IDs.

## Details

<a name="gap-18"></a>

### GAP-18: Completed imports can show less than 100%

- **Problem:** progress is the number of stored proteins divided by the number of entries in the file. Skipped entries are not counted.
- **Impact:** an import where every protein already exists ends as `COMPLETED` with 0%.
- **Start at:** `calculateProgress` in [ImportJobMapper](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/mapper/ImportJobMapper.java)
- **Done when:** a completed job shows 100%, and skipped entries count as processed while a job runs.

<a name="gap-19"></a>

### GAP-19: More client mistakes return 500

Found while fixing GAP-08, which covered six other requests.

| Request | Expected | Evidence |
|---|---|---|
| Malformed JSON body | `400` | test, which asserts the current `500` |
| Path or query value of the wrong type, such as a text ID | `400` | test, which asserts the current `500` |
| Gene list with an unknown `sort` field | `400` | test, which asserts the current `5xx` |
| Missing query parameter, such as `filterId` | `400` | code |
| Remote import with another user's filter | `403` | code |
| Unknown URL, or a known URL with the wrong method | `404` or `405` | run, returned `500` |
| Create an export without `X-Data-Provider` | `201` with `postgres`, the default elsewhere. An unknown value already works | run, returned `500`. The frontend always sends the header |

- **Impact:** same as GAP-08: no useful message for the user, and client mistakes look like server failures in monitoring.
- **Start at:** [GlobalExceptionHandler](../backend/libs/common-starter/src/main/java/com/bioinformatics/common/exception/GlobalExceptionHandler.java), [SavedFilterControllerTest](../backend/services/gene-service/src/test/java/com/bioinformatics/geneservice/savedfilter/controller/SavedFilterControllerTest.java)
- **Done when:** each row returns the expected status and has a controller test.

<a name="gap-21"></a>

### GAP-21: An export can start before it is saved

- **Problem:** the job starts in another thread while the transaction that saves the pipeline is still open. If the job is faster, it does not find the pipeline.
- **Impact:** the export fails, or its status is not updated. It did not happen in the tests.
- **Start at:** `createPipeline` in [ExportPipelineService](../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/service/ExportPipelineService.java)
- **Done when:** the job starts after the transaction is committed.

<a name="gap-22"></a>

### GAP-22: Failed exports do not show the real reason

- **Problem:** the pipeline stores the message of the outer exception. When the UniProt API fails halfway, the user sees "Unable to process chunk".
- **Impact:** users cannot tell a temporary UniProt problem from a bad request.
- **Start at:** `extractFailureMessage` in [ExportJobLifecycleListener](../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/listener/ExportJobLifecycleListener.java)
- **Done when:** the message names the cause, without internal details such as SQL.

<a name="gap-24"></a>

### GAP-24: Sorted searches can repeat or miss proteins between pages

- **Problem:** the gene list and the gene search sort only by the chosen field. Many proteins share the same organism or length, and PostgreSQL does not promise an order among them, so each page can order them differently.
- **Impact:** with a sort other than ID or accession, a user who goes through the pages can see a protein twice and miss another one. The totals are right. It did not happen with 351 proteins on the Compose stack, sorted by four such fields (2026-12-24).
- **Start at:** `getRequestPage` in [SearchRequestUtils](../backend/libs/common-starter/src/main/java/com/bioinformatics/common/models/SearchRequestUtils.java) and `listGenes` in [PostgresGeneService](../backend/services/gene-service/src/main/java/com/bioinformatics/geneservice/providers/postgres/gene/service/PostgresGeneService.java)
- **Done when:** the ID is added as the last sort field, and a test reads several pages of proteins with the same value.

<a name="gap-27"></a>

### GAP-27: File imports store comments and publications less cleanly

Found while fixing GAP-26, by comparing both imports of 1,286 proteins. The other compared fields are equal.

| Field | File import | Remote import |
|---|---|---|
| Comments | Wrapped lines are joined without a space (`receptorsthrough`), evidence tags stay in the text | Clean, but fewer comments, for example no `ALTERNATIVE PRODUCTS` |
| Publications | Title in quotes. Wrapped titles and author lists are joined without a space. The journal includes volume, pages, and year | Clean, journal name only |
| Lineage | The last name ends with a dot (`Homo.`) | Clean |
| Host organisms | Stored | Missing |
| Cross-references | Empty text when there is no extra information | Empty value (`null`) |
| Sequence checksum | CRC64 | MD5 |

- **Impact:** comments and titles are harder to read and to search after a file import.
- **Start at:** `CommentsProcessor` and the `Publication...` classes in the [line processors](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/uniprot/fileloader/processor/handler/). `WrappedLines` already joins lines correctly.
- **Done when:** `FileAndRemoteImportTest` also compares these fields. Decide first which comments and which checksum to keep.

<a name="gap-28"></a>

### GAP-28: Unknown feature types are ignored in UniProt mode

- **Problem:** in UniProt mode the feature filter only knows the names of the UniProt search page. Any other value, such as the catalog code `MOD_RES`, is dropped from the query.
- **Impact:** a saved filter made on the catalog returns every protein in UniProt mode, without a message. A remote import with that filter reads too much.
- **Start at:** `featureType` in both copies of `GeneSpecification` under `providers/uniprotkb` (gene-service and common-starter)
- **Done when:** a catalog code gives the matching UniProt query, and an unknown type gives an error or no results.

<a name="gap-29"></a>

### GAP-29: Unreviewed proteins have no protein name

- **Problem:** UniProt gives unreviewed proteins a submitted name (`SubName`) instead of a recommended one. Both imports only read the recommended name.
- **Impact:** the protein name of such entries is empty.
- **Start at:** `DescriptionLines` in import-service, and `extractProteinFullName` in [UniProtEntryMapper](../backend/libs/common-starter/src/main/java/com/bioinformatics/common/uniprot/mapper/UniProtEntryMapper.java)
- **Done when:** both imports store the first submitted name if there is no recommended name.
