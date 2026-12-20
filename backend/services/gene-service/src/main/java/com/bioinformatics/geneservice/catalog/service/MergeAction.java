package com.bioinformatics.geneservice.catalog.service;

/**
 * Outcome of applying the §3.2 merge semantics to a single protein entry.
 *
 * <ul>
 *   <li>{@link #CREATED}   – the accession did not exist; a new entry was built.</li>
 *   <li>{@link #UPDATED}   – at least one scalar or child field changed; revision must be incremented.</li>
 *   <li>{@link #UNCHANGED} – the incoming payload is a no-op (idempotent re-apply).</li>
 *   <li>{@link #STALE}     – the incoming {@code entry_version} is lower than the stored one; no-op.</li>
 * </ul>
 */
public enum MergeAction {
    CREATED,
    UPDATED,
    UNCHANGED,
    STALE
}

