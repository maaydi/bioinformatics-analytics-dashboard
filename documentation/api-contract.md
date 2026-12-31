# HTTP API reference

[Developer home](README.md) | [Validation](validation-rules.md) | [Authorization matrix](architecture/security.md#authorization-matrix) | [Gateway routes](architecture/platform.md#gateway-routes)

Paths below are **gateway paths**, the ones Angular uses. Send `Authorization: Bearer <access token>` everywhere except login and refresh. DTOs in code are the source for exact fields.

## Shared schemas

### Pagination

List endpoints return [PageResponse](../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/PageResponse.java). `page` starts at 0.

```json
{ "content": [], "page": 0, "size": 50, "totalElements": 0, "totalPages": 0 }
```

### Search criteria

[GeneSearchRequest](../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/GeneSearchRequest.java) is shared by search, count, filtered analytics, saved filters, and exports. All fields are optional and combined with AND. See its [limits](validation-rules.md#search--filter-request-rules).

### Proteins

| Shape | Backend | Angular |
|---|---|---|
| `ProteinSummary` (lists) | [ProteinSummaryDto](../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/ProteinSummaryDto.java) | [protein.model.ts](../frontend/src/app/core/models/protein.model.ts) |
| `ProteinDetail` (one entry, with features, GO terms, references, comments, publications) | [ProteinDetailDto](../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/ProteinDetailDto.java) | Same file |

### Errors

Services return this body:

```json
{ "status": 409, "error": "Conflict", "message": "...", "timestamp": "2026-12-23T10:00:00Z" }
```

| Status | Meaning |
|---|---|
| `400` | Validation failed, malformed JSON, missing parameter or upload, or unknown `X-Data-Provider` |
| `401` | Missing, invalid, or expired token. From the gateway, the body is empty |
| `403` | Role or ownership check failed |
| `404` | Not found, or a path the gateway does not expose (empty body) |
| `409` | Conflict: import already running, duplicate filter name, export not finished |
| `410` | Export pipeline was deleted |
| `413` | Upload too large, or an internal request over its [limits](validation-rules.md#internal-ingestion-rules) |
| `422` | Unsupported file type, or illegal argument such as a malformed import job ID |
| `429` | Rate limit reached |
| `500` | Anything else, including some client mistakes ([GAP-19](known-gaps.md#gap-19)) |
| `503`, `504` | From the gateway: the service is unavailable, or took too long to answer |

## 1. Gene / Protein Endpoints

Send `X-Data-Provider: postgres` (default) or `uniprotKb`. [Service page](services/gene-service.md).

| Method and path | Purpose | Notes |
|---|---|---|
| `GET /api/genes` | List proteins | `page` 0, `size` 50 (1–200), `sort` `id`, `direction` `asc` |
| `POST /api/genes/search` | Search with criteria | Page and sort go in the body |
| `POST /api/genes/count` | Count matches | Returns a number |
| `GET /api/genes/{accession}` | Protein detail | `404` if unknown |
| `GET /api/autocomplete` | Suggestions | `field` and `query` required; up to 10 strings |

## 2. Analytics Endpoints

[Service page](services/analytics-service.md). Prefix: `/api/analytics`.

| Metric | Dashboard (`GET`) | Filtered (`POST`, search criteria in the body) |
|---|---|---|
| KPIs | `/dashboard-kpis` | `/filters/dashboard-kpis` |
| Length histogram | `/length-histogram` | `/filters/length-histogram` |
| By organism | `/by-organism?limit=50` (1–200) | `/filters/by-organism` |
| Reviewed ratio | `/reviewed-ratio` | `/filters/reviewed-ratio` |
| Evidence levels | `/evidence-levels` | `/filters/evidence-levels` |
| Keyword frequency | `/keyword-frequency?limit=100` (1–500) | `/filters/keyword-frequency` |
| Length against weight | | `/filters/length-weight` |
| Compare two filter sets | | `/filters/compare` |

## 3. Import Admin Endpoints

ADMIN only. [Service page](services/import-service.md). Prefix: `/api/admin/import`.

| Method and path | Purpose | Notes |
|---|---|---|
| `POST /uniprot` | Upload a file | Multipart `file`; `202`, `422` if it is not a `.dat` file, or `409` if an import is running |
| `POST /uniprot/remote` | Import from UniProt | `filterId` parameter, a filter you own; `202`, `404` if unknown, or `409` |
| `GET /status` | List jobs | `page` 0, `size` 20 (1–200), newest first. When a job has ended, `skippedExisting` counts entries already in the catalog and `skippedInvalid` counts malformed or rejected ones |
| `GET /status/{jobId}` | Progress of one job | Job ID is a UUID |

Job statuses: `RUNNING`, `COMPLETED`, `FAILED`.

## 4. Saved Filters Endpoints

[Service page](services/gene-service.md).

| Method and path | Purpose | Notes |
|---|---|---|
| `GET /api/saved-filters` | List your filters | `page` 0, `size` 20 (1–200) |
| `POST /api/saved-filters` | Save a filter | Body: `name`, `filterJson`; `201`, or `409` if the name is taken |
| `GET /api/saved-filters/{id}` | Load a filter | Owner or ADMIN; `403` for other users |
| `DELETE /api/saved-filters/{id}` | Delete | Owner or ADMIN; `204` |

## 5. Authentication Endpoints

[Service page](services/auth-service.md). Prefix: `/api/auth`.

| Method and path | Purpose | Notes |
|---|---|---|
| `POST /login` | Sign in | Public. Body: `username`, `password`; returns both tokens |
| `POST /refresh` | Replace both tokens | Public. Body: `refreshToken`; the old one stops working |
| `POST /logout` | Revoke refresh tokens | `204` |
| `PUT /password` | Change password | See [password rules](validation-rules.md#authentication-rules) |
| `POST /service-token` | Issue a service token | ADMIN |
| `POST /client-credentials` | Issue a service token to a machine | HTTP Basic, directly on auth-service only; **does not work through the gateway** |

## 6. Export Endpoints

Owner only. [Service page](services/export-service.md). Prefix: `/api/v1/exports`.

| Method and path | Purpose | Notes |
|---|---|---|
| `GET /fields` | Fields you can export | |
| `POST /pipelines` | Create and start | `201`; uses the `X-Data-Provider` header |
| `GET /pipelines` | List your pipelines | Optional `status`; `page` 0, `size` 20 (1–50) |
| `GET /pipelines/{id}` | Pipeline details | |
| `GET /pipelines/{id}/status` | Progress | Poll this |
| `GET /pipelines/{id}/download` | File metadata as JSON | `409` if the export is not completed |
| `GET /pipelines/{id}/download-file` | The file itself | `409` if the export is not completed |
| `POST /pipelines/{id}/retry` | Run again as a new pipeline | `202`, or `409` if still running |
| `DELETE /pipelines/{id}` | Delete | `204` |

## 7. Audit Endpoints

`POST /api/v1/admin/audit`: paginated search, ADMIN only. The body holds `page` (default 0), `size` (default 20, 1–200) and the filters; every [field](../backend/services/audit-service/src/main/java/com/bioinformatics/auditservice/dto/AuditSearchRequest.java) is optional. [Service page](services/audit-service.md).

## Internal HTTP interfaces

Gene-service also exposes `/internal/v1/**` to other services. The gateway answers `404` for these paths. See [service-to-service calls](architecture/security.md#service-to-service-calls).

<a name="6-definition-of-done"></a>

## Changing an endpoint

Update the backend DTO, the Angular type and client, their tests, and this page. See [done means](constitution.md#done-means).
