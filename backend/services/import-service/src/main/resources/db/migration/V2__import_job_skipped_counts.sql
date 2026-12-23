-- FIX-001 (GAP-15): the import strategy never had an effect. Existing proteins are always skipped, and the
-- job now reports how many.
ALTER TABLE import_batch.import_job
    DROP COLUMN strategy,
    ADD COLUMN skipped_existing INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN skipped_invalid  INTEGER NOT NULL DEFAULT 0;
