# Merge Fixture Notes

The three inputs share accession `P12345`. `detailed.dat` uses UniProt `entry_version` 3; `stale-lower-entry-version.dat`
uses version 2 and should be counted as stale after version 3 has been imported. The light TSV row intentionally omits
detail fields and source version; on a supported import path those absent values must not erase the detailed record.

**Current limitation:** TSV import was removed on 2026-12-23 (FIX-001 task 2.3), so `light.tsv` can no longer be
imported. It only records which fields the light entry should have. Keep P0 task 0.9 open until another light input is
chosen, and do not report merge counts from this fixture.

The DAT records are small deterministic probes, not a substitute for the PERF-001 throughput fixture. A merge run
must verify preserved fields/children, `updated` and `stale` counters, technical `revision`, and event/outbox behavior
against the P4 implementation.