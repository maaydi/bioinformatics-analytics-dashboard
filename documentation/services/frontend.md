# Angular frontend

[Developer home](../README.md) | [UI guide](../DESIGN-SYSTEM-QUICK-REF.md) | [HTTP API](../api-contract.md) | [Known gaps](../known-gaps.md)

**Does:** the whole UI, with standalone components, signals, reactive forms, and lazy-loaded routes.

**Owns:** view and session state only. The backend is the source for all stored data.

## Routes

| Route | Page | Access |
|---|---|---|
| `/login` | Login | Public |
| `/` | Dashboard | Signed in |
| `/genes`, `/genes/:accession` | Protein search and detail | Signed in |
| `/analytics` | Filtered analytics and comparison | Signed in |
| `/saved-filters` | Saved filters | Signed in |
| `/exports` | Export pipelines | Signed in |
| `/admin/import` | Import and job status | ADMIN |

## Code map

| Folder in `frontend/src/app` | Contents |
|---|---|
| `core` | Guards, interceptors, API models, auth, theme, data provider |
| `features` | One folder per area, with its service, store, and components |
| `layout` | App shell and navigation |
| `shared` | Reusable components, directives, utilities |

## How it works

- **Session:** tokens are kept in `sessionStorage`. On a `401`, the [auth interceptor](../../frontend/src/app/core/interceptors/auth.interceptor.ts) refreshes the token and retries the request.
- **Data provider:** the user picks local or UniProt data. The choice is saved in `localStorage` (`gene-provider`), and an [interceptor](../../frontend/src/app/core/provider/data-provider.interceptor.ts) adds `X-Data-Provider` to gene, autocomplete, and export calls.
- **State:** shared feature state uses NgRx Signals stores, such as the [gene filter store](../../frontend/src/app/features/genes/state/filters.store.ts).
- **API calls** use gateway paths such as `/api/analytics`, not controller paths such as `/api/v1/analytics`.

## Where to change and test

Unit tests sit next to the code as `*.spec.ts`. End-to-end tests are in [`frontend/e2e/`](../../frontend/e2e/).

| Change | Entry point |
|---|---|
| Route or access rule | [app.routes.ts](../../frontend/src/app/app.routes.ts), [guards](../../frontend/src/app/core/guards/) |
| API type | [core/models](../../frontend/src/app/core/models/); keep it in step with the backend DTO |
| Page behavior | The service, store, or component in [`features/`](../../frontend/src/app/features/) |
| Reusable UI | [shared/components](../../frontend/src/app/shared/components/) and the [UI guide](../DESIGN-SYSTEM-QUICK-REF.md) |
