package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.*;
import com.bioinformatics.geneservice.catalog.entity.*;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Pure, I/O-free implementation of the §3.2 merge semantics (Q3/Q4).
 *
 * <p>Rules:
 * <ul>
 *   <li>Identity by {@code accession}; a new accession ⇒ {@link MergeAction#CREATED}.</li>
 *   <li>Present (non-null) scalar fields overwrite the stored value (last writer wins).</li>
 *   <li>Absent / {@code null} scalar fields keep the stored value.</li>
 *   <li>Staleness guard: incoming {@code entryVersion} present and lower than the stored one ⇒
 *       {@link MergeAction#STALE}; equal version ⇒ merge.</li>
 *   <li>Child collections are additive: matched by natural key ⇒ scalar merge; unmatched ⇒ insert.
 *       Absent or empty collections ⇒ no change. Nothing is ever deleted.</li>
 *   <li>Material change ⇒ {@link MergeAction#UPDATED}; otherwise {@link MergeAction#UNCHANGED}.</li>
 * </ul>
 *
 * <p>This class performs no I/O and is fully unit-testable.
 */
@Component
public final class ProteinMergePolicy {

    // ── public API ────────────────────────────────────────────────────────────

    /**
     * Applies the merge policy to a single entry.
     *
     * @param existing the stored entry, or {@code null} when the accession is new
     * @param incoming the incoming upsert payload
     * @return the merge outcome with the resulting entity and any new shared children
     */
    public MergeResult merge(ProteinEntry existing, ProteinEntryUpsert incoming) {
        if (existing == null) {
            var created = new ProteinEntry();
            mergeScalars(created, incoming);
            var children = mergeChildren(created, incoming);
            return MergeResult.created(created, children.newKeywords(), children.newGoTerms());
        }

        // Staleness guard (§3.2): incoming entryVersion present and lower than stored ⇒ no-op.
        if (isStale(existing, incoming)) {
            return MergeResult.stale(existing);
        }

        var changed = mergeScalars(existing, incoming);
        var children = mergeChildren(existing, incoming);
        changed |= children.changed();
        return changed
                ? MergeResult.updated(existing, children.newKeywords(), children.newGoTerms())
                : MergeResult.unchanged(existing);
    }

    /**
     * Merges incoming scalar fields onto the target entry (present fields win, absent fields keep).
     *
     * @param target   the entry to mutate (new or existing)
     * @param incoming the incoming upsert payload
     * @return {@code true} if at least one scalar field changed
     */
    public boolean mergeScalars(ProteinEntry target, ProteinEntryUpsert incoming) {
        var changed = false;

        changed |= overwrite(target::getAccession, target::setAccession, incoming.accession());
        changed |= overwrite(target::getEntryName, target::setEntryName, incoming.entryName());
        changed |= overwrite(target::getReviewed, target::setReviewed, incoming.reviewed());
        changed |= overwrite(target::getIntegratedDate, target::setIntegratedDate, incoming.integratedDate());
        changed |= overwrite(target::getSequenceDate, target::setSequenceDate, incoming.sequenceDate());
        changed |= overwrite(target::getUpdatedDate, target::setUpdatedDate, incoming.updatedDate());
        changed |= overwrite(target::getSequenceVersion, target::setSequenceVersion, incoming.sequenceVersion());
        changed |= overwrite(target::getEntryVersion, target::setEntryVersion, incoming.entryVersion());
        changed |= overwrite(target::getProteinFullName, target::setProteinFullName, incoming.proteinFullName());
        changed |= overwrite(target::getProteinShortName, target::setProteinShortName, incoming.proteinShortName());
        changed |= overwrite(target::getProteinEcNumber, target::setProteinEcNumber, incoming.proteinEcNumber());
        changed |= overwrite(target::getGeneNamePrimary, target::setGeneNamePrimary, incoming.geneNamePrimary());
        changed |= overwriteArray(target::getGeneNameSynonyms, target::setGeneNameSynonyms, incoming.geneNameSynonyms());
        changed |= overwriteArray(target::getGeneOrfNames, target::setGeneOrfNames, incoming.geneOrfNames());
        changed |= overwriteArray(target::getGeneOrderedLocus, target::setGeneOrderedLocus, incoming.geneOrderedLocus());
        changed |= overwrite(target::getOrganismName, target::setOrganismName, incoming.organismName());
        changed |= overwrite(target::getOrganismCommonName, target::setOrganismCommonName, incoming.organismCommonName());
        changed |= overwrite(target::getTaxid, target::setTaxid, incoming.taxid());
        changed |= overwriteArray(target::getLineage, target::setLineage, incoming.lineage());
        changed |= overwrite(target::getLength, target::setLength, incoming.length());
        changed |= overwrite(target::getMolecularWeight, target::setMolecularWeight, incoming.molecularWeight());
        changed |= overwrite(target::getSequenceChecksum, target::setSequenceChecksum, incoming.sequenceChecksum());
        changed |= overwrite(target::getSequence, target::setSequence, incoming.sequence());
        changed |= overwrite(target::getEvidenceLevel, target::setEvidenceLevel, incoming.evidenceLevel());
        changed |= overwrite(target::getMetadataJsonb, target::setMetadataJsonb, incoming.metadataJsonb());

        return changed;
    }

    /**
     * Additively merges all child collections by natural key.
     * Matched children get scalar merge; unmatched children are inserted.
     * Nothing is ever removed.
     *
     * @return a result carrying the changed flag and any new shared entities (keywords, go terms)
     */
    public ChildrenResult mergeChildren(ProteinEntry target, ProteinEntryUpsert incoming) {
        var newKeywords = new ArrayList<Keyword>();
        var newGoTerms = new ArrayList<GoTerm>();
        var changed = false;

        changed |= mergeKeywords(target, incoming, newKeywords);
        changed |= mergeGoTerms(target, incoming, newGoTerms);
        changed |= mergeFeatures(target, incoming);
        changed |= mergeCrossReferences(target, incoming);
        changed |= mergeHostOrganisms(target, incoming);
        changed |= mergeComments(target, incoming);
        changed |= mergePublications(target, incoming);

        return new ChildrenResult(changed, newKeywords, newGoTerms);
    }

    // ── child merge implementations ───────────────────────────────────────────

    /**
     * Keywords: incoming is {@code List<String>} (names).
     * Natural key: name. New names become new {@link Keyword} entities.
     */
    private boolean mergeKeywords(ProteinEntry target, ProteinEntryUpsert incoming, List<Keyword> newKeywords) {
        var incomingNames = incoming.keywords();
        if (incomingNames == null || incomingNames.isEmpty()) {
            return false;
        }

        var existingNames = target.getKeywords().stream()
                .map(Keyword::getName)
                .collect(Collectors.toSet());

        var changed = false;
        for (var name : incomingNames) {
            if (existingNames.contains(name)) {
                continue; // already linked
            }
            var kw = new Keyword();
            kw.setName(name);
            target.getKeywords().add(kw);
            newKeywords.add(kw);
            existingNames.add(name); // guard against duplicates within a single payload
            changed = true;
        }
        return changed;
    }

    /**
     * GO terms: natural key is {@code goId}.
     * Matched ⇒ merge aspect/description; unmatched ⇒ new {@link GoTerm}.
     * The evidence code belongs to the link with this protein, so it is merged on the entry.
     */
    private boolean mergeGoTerms(ProteinEntry target, ProteinEntryUpsert incoming, List<GoTerm> newGoTerms) {
        var incomingTerms = incoming.goTerms();
        if (incomingTerms == null || incomingTerms.isEmpty()) {
            return false;
        }

        var existingByGoId = target.getGoTerms().stream()
                .collect(Collectors.toMap(GoTerm::getGoId, t -> t, (a, _) -> a));

        var changed = false;
        for (var up : coalesce(incomingTerms, GoTermUpsert::goId, (first, last) -> new GoTermUpsert(
                last.goId(), preferPresent(first.aspect(), last.aspect()),
                preferPresent(first.description(), last.description()),
                preferPresent(first.evidenceCode(), last.evidenceCode()))).values()) {
            changed |= overwrite(() -> target.getGoEvidenceCodes().get(up.goId()),
                    code -> target.getGoEvidenceCodes().put(up.goId(), code), up.evidenceCode());
            var existing = existingByGoId.get(up.goId());
            if (existing != null) {
                changed |= mergeGoTermFields(existing, up.aspect(), up.description());
            } else {
                var gt = new GoTerm();
                gt.setGoId(up.goId());
                gt.setAspect(up.aspect());
                gt.setDescription(up.description());
                target.getGoTerms().add(gt);
                newGoTerms.add(gt);
                changed = true;
            }
        }
        return changed;
    }

    static boolean mergeGoTermFields(GoTerm target, Character aspect, String description) {
        var changed = overwrite(target::getAspect, target::setAspect, aspect);
        changed |= overwrite(target::getDescription, target::setDescription, description);
        return changed;
    }

    /**
     * Features: natural key is (featureType, startPos, endPos, note).
     */
    private boolean mergeFeatures(ProteinEntry target, ProteinEntryUpsert incoming) {
        var incomingFeatures = incoming.features();
        if (incomingFeatures == null || incomingFeatures.isEmpty()) {
            return false;
        }

        var existingByKey = target.getFeatures().stream()
                .collect(Collectors.toMap(
                        f -> new FeatureKey(f.getFeatureType(), f.getStartPos(), f.getEndPos(), f.getNote()),
                        f -> f, (a, _) -> a));

        var changed = false;
        var featuresByKey = coalesce(incomingFeatures,
                up -> new FeatureKey(up.featureType(), up.startPos(), up.endPos(), up.note()),
                (first, last) -> new ProteinFeatureUpsert(last.featureType(), last.startPos(), last.endPos(), last.note(),
                        preferPresent(first.featureId(), last.featureId()), preferPresent(first.evidence(), last.evidence())));
        for (var item : featuresByKey.entrySet()) {
            var up = item.getValue();
            var existing = existingByKey.get(item.getKey());
            if (existing != null) {
                var c = overwrite(existing::getNote, existing::setNote, up.note());
                c |= overwrite(existing::getFeatureId, existing::setFeatureId, up.featureId());
                c |= overwrite(existing::getEvidence, existing::setEvidence, up.evidence());
                changed |= c;
            } else {
                var pf = new ProteinFeature();
                pf.setProtein(target);
                pf.setFeatureType(up.featureType());
                pf.setStartPos(up.startPos());
                pf.setEndPos(up.endPos());
                pf.setNote(up.note());
                pf.setFeatureId(up.featureId());
                pf.setEvidence(up.evidence());
                target.getFeatures().add(pf);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Cross-references: natural key is (source, identifier).
     */
    private boolean mergeCrossReferences(ProteinEntry target, ProteinEntryUpsert incoming) {
        var incomingXrefs = incoming.crossReferences();
        if (incomingXrefs == null || incomingXrefs.isEmpty()) {
            return false;
        }

        var existingByKey = target.getCrossReferences().stream()
                .collect(Collectors.toMap(
                        x -> new XrefKey(x.getSource(), x.getIdentifier()),
                        x -> x, (a, _) -> a));

        var changed = false;
        var xrefsByKey = coalesce(incomingXrefs, up -> new XrefKey(up.source(), up.identifier()),
                (first, last) -> new CrossReferenceUpsert(last.source(), last.identifier(),
                        preferPresent(first.secondaryId(), last.secondaryId()),
                        preferPresent(first.tertiaryInfo(), last.tertiaryInfo())));
        for (var item : xrefsByKey.entrySet()) {
            var up = item.getValue();
            var existing = existingByKey.get(item.getKey());
            if (existing != null) {
                var c = overwrite(existing::getSecondaryId, existing::setSecondaryId, up.secondaryId());
                c |= overwrite(existing::getTertiaryInfo, existing::setTertiaryInfo, up.tertiaryInfo());
                changed |= c;
            } else {
                var xr = new CrossReference();
                xr.setProtein(target);
                xr.setSource(up.source());
                xr.setIdentifier(up.identifier());
                xr.setSecondaryId(up.secondaryId());
                xr.setTertiaryInfo(up.tertiaryInfo());
                target.getCrossReferences().add(xr);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Host organisms: natural key is {@code taxid}.
     */
    private boolean mergeHostOrganisms(ProteinEntry target, ProteinEntryUpsert incoming) {
        var incomingHosts = incoming.hostOrganisms();
        if (incomingHosts == null || incomingHosts.isEmpty()) {
            return false;
        }

        var existingByTaxid = target.getHostOrganisms().stream()
                .collect(Collectors.toMap(HostOrganism::getTaxid, h -> h, (a, _) -> a));

        var changed = false;
        for (var up : coalesce(incomingHosts, HostOrganismUpsert::taxid, (first, last) -> new HostOrganismUpsert(
                last.taxid(), preferPresent(first.name(), last.name()))).values()) {
            var existing = existingByTaxid.get(up.taxid());
            if (existing != null) {
                changed |= overwrite(existing::getName, existing::setName, up.name());
            } else {
                var ho = new HostOrganism();
                ho.setProtein(target);
                ho.setTaxid(up.taxid());
                ho.setName(up.name());
                target.getHostOrganisms().add(ho);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Comments: natural key is (commentType, text).
     */
    private boolean mergeComments(ProteinEntry target, ProteinEntryUpsert incoming) {
        var incomingComments = incoming.comments();
        if (incomingComments == null || incomingComments.isEmpty()) {
            return false;
        }

        var existingByKey = target.getComments().stream()
                .collect(Collectors.toMap(
                        c -> new CommentKey(c.getCommentType(), c.getText()),
                        c -> c, (a, _) -> a));

        var changed = false;
        for (var up : incomingComments) {
            var key = new CommentKey(up.commentType(), up.text());
            var existing = existingByKey.get(key);
            if (existing != null) {
                changed |= overwrite(existing::getText, existing::setText, up.text());
            } else {
                var pc = new ProteinComment();
                pc.setProtein(target);
                pc.setCommentType(up.commentType());
                pc.setText(up.text());
                target.getComments().add(pc);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Publications: natural key is pubmedId, else doi, else (authors+title+journal).
     */
    private boolean mergePublications(ProteinEntry target, ProteinEntryUpsert incoming) {
        var incomingPubs = incoming.publications();
        if (incomingPubs == null || incomingPubs.isEmpty()) {
            return false;
        }

        var existingByKey = target.getPublications().stream()
                .collect(Collectors.toMap(
                        p -> publicationKey(p.getPubmedId(), p.getDoi(), p.getAuthors(), p.getTitle(), p.getJournal()),
                        p -> p, (a, _) -> a));

        var changed = false;
        var publicationsByKey = coalesce(incomingPubs,
                up -> publicationKey(up.pubmedId(), up.doi(), up.authors(), up.title(), up.journal()),
                (first, last) -> new ProteinPublicationUpsert(
                        preferPresent(first.refNumber(), last.refNumber()),
                        preferPresent(first.pubmedId(), last.pubmedId()), preferPresent(first.doi(), last.doi()),
                        preferPresent(first.authors(), last.authors()), preferPresent(first.title(), last.title()),
                        preferPresent(first.journal(), last.journal())));
        for (var item : publicationsByKey.entrySet()) {
            var up = item.getValue();
            var existing = existingByKey.get(item.getKey());
            if (existing != null) {
                var c = overwrite(existing::getRefNumber, existing::setRefNumber, up.refNumber());
                c |= overwrite(existing::getPubmedId, existing::setPubmedId, up.pubmedId());
                c |= overwrite(existing::getDoi, existing::setDoi, up.doi());
                c |= overwrite(existing::getAuthors, existing::setAuthors, up.authors());
                c |= overwrite(existing::getTitle, existing::setTitle, up.title());
                c |= overwrite(existing::getJournal, existing::setJournal, up.journal());
                changed |= c;
            } else {
                var pp = new ProteinPublication();
                pp.setProtein(target);
                pp.setRefNumber(up.refNumber());
                pp.setPubmedId(up.pubmedId());
                pp.setDoi(up.doi());
                pp.setAuthors(up.authors());
                pp.setTitle(up.title());
                pp.setJournal(up.journal());
                target.getPublications().add(pp);
                changed = true;
            }
        }
        return changed;
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private static <K, T> Map<K, T> coalesce(Set<T> incoming, Function<T, K> key, BinaryOperator<T> merge) {
        // Compare only the final value per key so intermediate overwrites don't mark a replay as changed.
        return incoming.stream().collect(Collectors.toMap(key, Function.identity(), merge, LinkedHashMap::new));
    }

    private static <T> T preferPresent(T first, T last) {
        return last != null ? last : first;
    }

    /**
     * @return {@code true} if the incoming value is present and differs from the stored one
     */
    private static <T> boolean overwrite(java.util.function.Supplier<T> getter,
                                         java.util.function.Consumer<T> setter,
                                         T incoming) {
        if (incoming == null) {
            return false; // absent ⇒ keep stored value
        }
        T stored = getter.get();
        if (java.util.Objects.equals(stored, incoming)) {
            return false;
        }
        setter.accept(incoming);
        return true;
    }

    private boolean overwriteArray(java.util.function.Supplier<String[]> getter,
                                   java.util.function.Consumer<String[]> setter,
                                   String[] incoming) {
        if (incoming == null) {
            return false;
        }
        String[] stored = getter.get();
        if (Arrays.equals(stored, incoming)) {
            return false;
        }
        setter.accept(incoming);
        return true;
    }

    /**
     * §3.2 staleness guard: incoming {@code entryVersion} present and lower than the stored one.
     * Equal version ⇒ merge (enrichment of the same UniProt release).
     */
    private boolean isStale(ProteinEntry existing, ProteinEntryUpsert incoming) {
        Short incomingVersion = incoming.entryVersion();
        Short storedVersion = existing.getEntryVersion();
        return incomingVersion != null && storedVersion != null && incomingVersion < storedVersion;
    }

    // ── natural-key helpers ───────────────────────────────────────────────────
    //
    // Natural keys are records, not string concatenations: record equality keeps
    // {@code null} distinct from the literal string {@code "null"}, is immune to
    // delimiter injection (a {@code |} inside a component), and — unlike
    // {@code String.hashCode()} / {@code Objects.hash} — cannot collide for
    // distinct values.

    private record FeatureKey(String featureType, Integer startPos, Integer endPos, String note) {
    }

    private record XrefKey(String source, String identifier) {
    }

    private record CommentKey(String commentType, String text) {
    }

    private record PublicationKey(String pubmedId, String doi, String authors, String title, String journal) {
    }

    /**
     * Publication fallback chain: {@code pubmedId} → {@code doi} → citation triple
     * (authors, title, journal). A present higher-priority identifier short-circuits
     * the chain, so a row keyed by {@code pubmedId} never matches on doi/citation
     * alone. Unused components are normalized to {@code null} so that, e.g., two
     * rows sharing a {@code pubmedId} but differing in doi still produce the same key.
     */
    private static PublicationKey publicationKey(String pubmedId, String doi, String authors, String title, String journal) {
        if (pubmedId != null) {
            return new PublicationKey(pubmedId, null, null, null, null);
        }
        if (doi != null) {
            return new PublicationKey(null, doi, null, null, null);
        }
        return new PublicationKey(null, null, authors, title, journal);
    }
    // ── result record ─────────────────────────────────────────────────────────

    /**
     * Carries the outcome of a child-collection merge: whether anything changed
     * and any new shared entities (keywords, GO terms) that the caller must persist.
     */
    public record ChildrenResult(boolean changed, List<Keyword> newKeywords, List<GoTerm> newGoTerms) {
    }
}