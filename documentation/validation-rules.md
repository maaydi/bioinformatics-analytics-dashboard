# Validation reference

[Developer home](README.md) | [HTTP API](api-contract.md) | [Domain model](domain-model.md)

Rules are enforced in three places: Bean Validation on request DTOs (`400`), business checks in services (`409`, `422`), and database constraints in Flyway SQL. Frontend validation only improves feedback.

## Search / Filter Request Rules

[GeneSearchRequest](../backend/libs/gene-model-lib/src/main/java/com/bioinformatics/gene/model/v1/GeneSearchRequest.java). All criteria are optional.

| Field | Rule |
|---|---|
| `globalSearch` | Up to 200 characters |
| `accession`, `entryName`, `geneNamePrimary`, `organism` | Up to 20, 50, 100, and 300 characters |
| `taxid` | Greater than 0 |
| `lengthMin`, `lengthMax` | At least 1, at most 100,000; min must not exceed max |
| `molecularWeightMin`, `molecularWeightMax` | Min at least 1; min must not exceed max |
| `evidenceLevels` | Each 1–5 |
| `keywords` | Up to 10, each up to 100 characters |
| `goTermId`, `goAspect` | `GO:` plus 7 digits; `P`, `F`, or `C` |
| `page`, `size`, `direction` | From 0; 1–200; `asc` or `desc` |

## Import Request Rules

| Rule | Result |
|---|---|
| File must not be empty | `400` |
| File extension must be `.dat` or `.tsv` ([config](../backend-config/import-service.yml)). MIME type is not checked | `500` today; `422` was intended ([GAP-08](known-gaps.md#gap-08)) |
| File up to 2 GB by default (`SPRING_SERVLET_MULTIPART_MAX_FILE_SIZE`) | `413` |
| `file` and `strategy` must be present. `strategy` accepts any text and has no real effect ([GAP-15](known-gaps.md#gap-15)) | `500` if missing |
| Only one import at a time | `409` |

Record contents are checked later, during the job. An entry without an accession or entry name is skipped. See [how a job runs](services/import-service.md#how-a-job-runs).

> The extension error is `500` because Bean Validation wraps the exception thrown by [FileTypeValidator](../backend/services/import-service/src/main/java/com/bioinformatics/importservice/validator/FileTypeValidator.java) before the error handler sees it.

## Authentication Rules

| Field | Rule |
|---|---|
| `username` (login) | 3–50 characters |
| `password` (login) | Not blank. No complexity rule, so existing passwords keep working |
| New password | At least 12 characters, with an uppercase letter, a lowercase letter, and a digit |

The new-password rule comes from [ChangePasswordRequest](../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/dto/ChangePasswordRequest.java). The `min-length: 8` setting in the auth configuration does not change it.

## Saved Filter Rules

| Field | Rule |
|---|---|
| `name` | Not blank, up to 100 characters, unique per user (`409`) |
| `filterJson` | Required; follows the search rules above |

## Export, audit, and database checks

| Request | Rules |
|---|---|
| [Export pipeline](../backend/services/export-service/src/main/java/com/bioinformatics/exportservice/dto/ExportPipelineCreateRequest.java) | `name` required, up to 200 characters; `description` up to 500; `filter` and `format` required; `fieldSchema` 1–50 field names without duplicates |
| [Audit search](../backend/services/audit-service/src/main/java/com/bioinformatics/auditservice/dto/AuditSearchRequest.java) | `page` from 0 and `size` 1–200, send both; `direction` `asc` or `desc`; `startDate` before `endDate` |
| Catalog tables | Constraints in the [gene migrations](../backend/services/gene-service/src/main/resources/migration/) |

## Adding a rule

Put field rules on the DTO and cover them with a controller test. For a business rule, throw an exception that [GlobalExceptionHandler](../backend/libs/common-starter/src/main/java/com/bioinformatics/common/exception/GlobalExceptionHandler.java) already maps. Do not throw from inside a `ConstraintValidator`: return `false` instead, or the client gets a `500`.
