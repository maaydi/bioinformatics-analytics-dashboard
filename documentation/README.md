# Developer documentation

The dashboard lets users search UniProt remotely, import data into PostgreSQL, and explore, analyze, or export the results.

**New here?** Read these three pages in order:

1. [System architecture](architecture/system.md): services, data ownership, main flows
2. [Security](architecture/security.md): tokens, roles, service-to-service calls
3. [Local development](local-development.md): run the stack, log in, run tests

Then open only the page for the part you are changing.

| I want to change... | Page |
|---|---|
| Search, protein detail, autocomplete, saved filters | [Gene service](services/gene-service.md) |
| File or remote import, import job status | [Import service](services/import-service.md) |
| Dashboard metrics, filtered analytics, stale numbers | [Analytics service](services/analytics-service.md) |
| Export pipelines and downloads | [Export service](services/export-service.md) |
| Login, tokens, passwords | [Auth service](services/auth-service.md) |
| Audit events and audit search | [Audit service](services/audit-service.md) |
| Angular pages, state, UI | [Frontend](services/frontend.md), [UI guide](DESIGN-SYSTEM-QUICK-REF.md) |
| Gateway, config, ports, caching, deployment | [Platform](architecture/platform.md) |

**Planning the next work?** See the [known gaps](known-gaps.md): open defects with priority, entry point, and done criteria.

## Reference

[HTTP API](api-contract.md) · [Validation rules](validation-rules.md) · [Domain model](domain-model.md) · [Events](event-catalog.md) · [Glossary](glossary.md) · [Contribution rules](constitution.md)

## Repository layout

| Path | Contents |
|---|---|
| `backend/services/` | Six business services: gene, import, analytics, export, auth, audit |
| `backend/infrastructure/` | API gateway, Config Server, Eureka discovery server |
| `backend/libs/common-starter` | Shared infrastructure: security, cache, datasource routing, Kafka, audit, rate limiting, error handling. Also holds the legacy catalog entities and UniProt client |
| `backend/libs/gene-model-lib` | Versioned gene contracts: DTOs, internal HTTP clients, catalog events |
| `backend/libs/shared-models` | Kafka payloads, audit enums, header names |
| `frontend/` | Angular application |
| `backend-config/` | YAML served by Config Server |
| `devops/` | Docker files, Kubernetes manifests, helper scripts |

The [original backlog](plan.md) and the [implementation tickets](implementation/README.md) are history. They do not describe current behavior.
