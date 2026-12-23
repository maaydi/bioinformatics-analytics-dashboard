-- ============================================================
-- V2__catalog_traceability.sql
-- Adds catalog traceability columns, ingestion ledger, and
-- transactional outbox for reliable event publication.
--
-- Authoritative DDL source: documentation/domain-model.md
-- DO NOT modify column types or names without updating domain-model.md.
-- ============================================================

-- ── protein_entry traceability columns ───────────────────────
ALTER TABLE public.protein_entry
    ADD COLUMN revision          BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN last_ingestion_id TEXT;

CREATE INDEX idx_pe_revision ON public.protein_entry (revision);

-- ── protein_ingestion ────────────────────────────────────────
CREATE TABLE public.protein_ingestion (
    id              TEXT PRIMARY KEY,
    source_service  TEXT NOT NULL,
    source_type     TEXT NOT NULL CHECK (source_type IN ('FILE_DAT', 'FILE_TSV', 'UNIPROT_API')),
    initiated_by    TEXT,
    status          TEXT NOT NULL DEFAULT 'IN_PROGRESS'
                    CHECK (status IN ('IN_PROGRESS', 'COMPLETED', 'FAILED')),
    created_count   INTEGER NOT NULL DEFAULT 0,
    updated_count   INTEGER NOT NULL DEFAULT 0,
    unchanged_count INTEGER NOT NULL DEFAULT 0,
    stale_count     INTEGER NOT NULL DEFAULT 0,
    rejected_count  INTEGER NOT NULL DEFAULT 0,
    started_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at    TIMESTAMPTZ
);

CREATE INDEX idx_pi_status ON public.protein_ingestion (status);
CREATE INDEX idx_pi_started ON public.protein_ingestion (started_at DESC);

-- ── catalog_outbox ───────────────────────────────────────────
CREATE SEQUENCE public.catalog_outbox_seq INCREMENT BY 500;

CREATE TABLE public.catalog_outbox (
    id                BIGINT PRIMARY KEY DEFAULT nextval('public.catalog_outbox_seq'),
    aggregate_type    TEXT NOT NULL,
    aggregate_id      TEXT NOT NULL,
    aggregate_version BIGINT,
    event_type        TEXT NOT NULL,
    topic             TEXT NOT NULL,
    message_key       TEXT NOT NULL,
    payload           JSONB NOT NULL,
    correlation_id    TEXT,
    occurred_at       TIMESTAMPTZ NOT NULL,
    published_at      TIMESTAMPTZ,
    attempts          INTEGER NOT NULL DEFAULT 0,
    last_error        TEXT
);

CREATE INDEX idx_co_unpublished ON public.catalog_outbox (id) WHERE published_at IS NULL;
CREATE INDEX idx_co_aggregate   ON public.catalog_outbox (aggregate_type, aggregate_id);
CREATE INDEX idx_co_topic       ON public.catalog_outbox (topic);

