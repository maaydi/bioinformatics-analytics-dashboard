# Glossary

[Developer home](README.md)

| Term | Meaning in this project |
|---|---|
| UniProtKB | External knowledgebase queried in remote mode. Swiss-Prot is the reviewed section; TrEMBL is the unreviewed section. |
| Accession / entry name | An accession identifies a protein entry and keys the local catalog record. The entry name is a separate mnemonic label. |
| Evidence level | UniProt's category for the evidence of a protein's existence, represented by levels 1–5. |
| GO term / aspect | Gene Ontology annotation; aspects are biological process (`P`), molecular function (`F`), and cellular component (`C`). |
| TaxID / lineage | NCBI Taxonomy identifier and the hierarchy of taxa for an organism. |
| Remote / local provider | Gene exploration reads from UniProt or PostgreSQL respectively. Remote browsing is distinct from running an import. |
| Catalog | The UniProt-derived entries and related records stored in PostgreSQL. [Gene-service](services/gene-service.md) owns the schema, not all current access to it. |
| Import job / chunk | A Spring Batch run and a bounded unit of work within it. See the [import service](services/import-service.md). |
| Materialized view | A stored PostgreSQL query result; dashboard aggregates can lag behind catalog writes until [analytics refreshes the views](services/analytics-service.md). |
| DTO / JPA entity | An API or data transfer type versus a model mapped to storage. See the [HTTP reference](api-contract.md) and [domain model](domain-model.md). |
| Flyway history / schema ownership | Applied migrations tracked for each service's schema. Ownership does not imply a separate database or eliminate transitional shared access. |
| Event ID / job ID / correlation ID | An event identity, an import or export job identity, and a trace across service boundaries. They serve different purposes; see the [event catalog](event-catalog.md). |
| Outbox | Database storage for events intended for later publication. The gene-service outbox is [not active yet](architecture/system.md#current-versus-planned). |
| JWT | JSON Web Token used by the [auth service](services/auth-service.md). Access and refresh tokens have distinct purposes; see [token types](architecture/security.md#token-types). |
| MVP / NFR | Minimum viable product and non-functional requirement. Historical product scope is in the [backlog](plan.md); treat performance goals as targets unless measured. |
| Definition of done | Current change requirements in the [contribution guide](constitution.md#done-means), not the historical story checklist. |
