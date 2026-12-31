-- ============================================================
-- V3__catalog_outbox_relay.sql
-- State that the outbox relay needs to retry a row later and to
-- give up on it, and an index for the retention cleanup.
-- ============================================================

ALTER TABLE public.catalog_outbox
    ADD COLUMN next_attempt_at TIMESTAMPTZ,
    ADD COLUMN failed_at       TIMESTAMPTZ;

COMMENT ON COLUMN public.catalog_outbox.attempts IS 'Failed attempts caused by the row itself, not by an unavailable broker';
COMMENT ON COLUMN public.catalog_outbox.next_attempt_at IS 'The relay leaves the row alone until then';
COMMENT ON COLUMN public.catalog_outbox.failed_at IS 'Set when the relay gave up on the row (poison row)';

CREATE INDEX idx_co_published ON public.catalog_outbox (published_at) WHERE published_at IS NOT NULL;
