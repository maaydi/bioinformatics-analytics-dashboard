# Frontend design and UX guide

[Developer home](README.md) | [Angular frontend](services/frontend.md)

## Style guide

Tokens and mixins live in [`_design-system.scss`](../frontend/src/styles/_design-system.scss), light and dark colors in [`_theme-variables.scss`](../frontend/src/styles/_theme-variables.scss). Use them instead of raw values.

| Concern | Use |
|---|---|
| Colors | `--color-*`, `--chip-*`, `--status-*`, or Material `--mat-sys-*`. Define a new color for both `.light-theme` and `.dark-theme` |
| Text | Mixins `text-headline-sm`, `text-title-md/sm`, `text-body-md/sm`, `text-label-md/sm`, `text-caption`, `text-mono` |
| Spacing | `$spacing-xs` 4px, `sm` 8px, `md` 12px, `lg` 16px, `xl` 24px, `2xl` 32px |
| Breakpoints | `respond-to()` and `respond-up-to()` with `sm` 640px, `md` 1024px, `lg` 1366px, `xl` 1920px, `2xl` 2560px |
| Focus | `focus-ring` and `focus-visible` mixins; keep the outline |
| Theme switch | Class on `<html>`, set by `ThemeService`, not `prefers-color-scheme` |

Conventions:

- Build on Angular Material and reactive forms instead of writing custom basic controls.
- Let the backend filter, sort, and page large data sets.
- Debounce free-text search by about 300 ms. Filter panels apply on an explicit button.
- Ask for confirmation with `ConfirmDialogComponent` before a destructive action.

## Component catalog

| Need | Use or inspect |
|---|---|
| Server-paginated gene results | [GenesTable](../frontend/src/app/features/genes/genes-table/) with [ResultHeader](../frontend/src/app/features/genes/result-header/) for paging and sort controls. Reuse the AG Grid wrapper instead of putting request logic in cells. |
| Search, filters, and active chips | [Global search](../frontend/src/app/features/genes/global-search/), [Gene filter](../frontend/src/app/features/genes/gene-filter/), and [Active filters](../frontend/src/app/features/genes/active-filters/). Coordinate filter state through the [store](../frontend/src/app/features/genes/state/filters.store.ts). |
| Dashboard and comparison charts | [Shared analytics components](../frontend/src/app/shared/components/analytics/); use existing chart wrappers before adding another. |
| Inputs, dialogs, loading, and empty states | [Shared components](../frontend/src/app/shared/components/), including generic autocomplete, range input, confirm dialog, loading spinner, and empty state. |

## Component creation checklist

1. Reuse a feature or shared component first. Keep standalone components typed and separate API calls and state from presentation.
2. Use shared tokens and test light and dark themes at narrow and wide layouts. Keep controls keyboard-operable with visible focus, accessible names, and status feedback beyond color alone.
3. Cover loading, error, empty, and normal data states as applicable. Keep focus predictable when a dialog closes or results change.
4. Update the co-located component tests. For changes to the Genes grid, check the [alignment spec](../frontend/e2e/genes-grid-alignment.spec.ts). Use the [axe smoke spec](../frontend/e2e/axe-smoke.spec.ts) for automated accessibility checks and verify keyboard behavior separately.
