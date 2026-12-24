package com.bioinformatics.common.uniprot.mapper;


import com.bioinformatics.common.gene.entity.*;
import com.bioinformatics.common.gene.entity.Keyword;
import com.bioinformatics.common.uniprot.FeatureTypeCodes;
import com.bioinformatics.common.uniprot.dto.*;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.bioinformatics.common.uniprot.UniprotMapperUtils.*;


/**
 * Maps a {@link UniProtEntry} (UniProtKB REST response DTO) to a {@link ProteinEntry} JPA aggregate.
 *
 * <p>Design notes:
 * <ul>
 *   <li>Child entities ({@link ProteinFeature}, {@link ProteinComment}, {@link ProteinPublication},
 *       {@link CrossReference}) have their {@code protein} back-reference set eagerly so callers
 *       can persist them directly via {@code ProteinAggregateItemWriter}.</li>
 *   <li>{@link GoTerm} and {@link Keyword} objects are created without a DB id — the persistence
 *       layer is responsible for upsert logic (find-or-create).</li>
 *   <li>The {@link ProteinEntry#getHostOrganisms()} collection is intentionally left empty:
 *       host-organism data is not present in the current {@link UniProtEntry} DTO.</li>
 * </ul>
 */
@Component
public class UniProtEntryMapper {


    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Converts a {@link UniProtEntry} to a fully populated {@link ProteinEntry} aggregate.
     *
     * @param source non-null UniProt REST entry
     * @return a detached {@link ProteinEntry} ready for persistence
     */
    public ProteinEntry toProteinEntry(UniProtEntry source) {
        Objects.requireNonNull(source, "UniProtEntry must not be null");

        final ProteinEntry entry = buildCoreEntry(source);

        entry.setKeywords(mapKeywords(source.keywords()));
        entry.setFeatures(mapFeatures(source.features(), entry));
        entry.setGoTerms(mapGoTerms(source.uniProtKBCrossReferences()));
        entry.setGoEvidenceCodes(mapGoEvidenceCodes(source.uniProtKBCrossReferences()));
        entry.setCrossReferences(mapCrossReferences(source.uniProtKBCrossReferences(), entry));
        entry.setComments(mapComments(source.comments(), entry));
        entry.setPublications(mapPublications(source.references(), entry));

        return entry;
    }

    // ── Core scalar fields ────────────────────────────────────────────────────

    private ProteinEntry buildCoreEntry(UniProtEntry src) {
        return ProteinEntry.builder()
                .accession(src.primaryAccession())
                .entryName(src.uniProtkbId())
                .reviewed(SWISSPROT_ENTRY_TYPE.equals(src.entryType()))
                .integratedDate(auditDate(src.entryAudit(), AuditDateField.FIRST_PUBLIC))
                .sequenceDate(auditDate(src.entryAudit(), AuditDateField.LAST_SEQUENCE_UPDATE))
                .updatedDate(auditDate(src.entryAudit(), AuditDateField.LAST_ANNOTATION_UPDATE))
                .sequenceVersion(auditShort(src.entryAudit(), AuditShortField.SEQUENCE_VERSION))
                .entryVersion(auditShort(src.entryAudit(), AuditShortField.ENTRY_VERSION))
                .proteinFullName(extractProteinFullName(src.proteinDescription()))
                .proteinShortName(firstRecommended(src.proteinDescription(), RecommendedName::shortNames))
                .proteinEcNumber(firstRecommended(src.proteinDescription(), RecommendedName::ecNumbers))
                .geneNamePrimary(extractPrimaryGeneName(src.genes()))
                .geneNameSynonyms(extractGeneNameSynonyms(src.genes()))
                .geneOrfNames(extractGeneOrfNames(src.genes()))
                .geneOrderedLocus(null) // not present in current DTO
                .organismName(safeOrganism(src).scientificName())
                .organismCommonName(safeOrganism(src).commonName())
                .taxid(safeOrganism(src).taxonId())
                .lineage(lineageArray(src.organism()))
                .length(src.sequence() != null ? src.sequence().length() : 0)
                .molecularWeight(src.sequence() != null ? src.sequence().molWeight() : null)
                .sequenceChecksum(src.sequence() != null ? src.sequence().md5() : null)
                .sequence(src.sequence() != null ? src.sequence().value() : null)
                .evidenceLevel(toEvidenceLevel(src.proteinExistence()))
                .build();
    }

    // ── Protein name ──────────────────────────────────────────────────────────

    private String extractProteinFullName(ProteinDescription desc) {
        if (desc == null) return null;
        var rec = desc.recommendedName();
        if (rec == null) return null;
        var fn = rec.fullName();
        return fn != null ? fn.value() : null;
    }

    /** Returns the first value, which is the one UniProt prefers, or {@code null}. */
    private String firstRecommended(ProteinDescription desc, Function<RecommendedName, List<FullName>> values) {
        if (desc == null || desc.recommendedName() == null) return null;
        var names = values.apply(desc.recommendedName());
        return names == null || names.isEmpty() ? null : names.getFirst().value();
    }

    // ── Gene names ────────────────────────────────────────────────────────────

    /**
     * Returns the primary gene name from the first {@link Gene} in the list.
     * UniProt guarantees the first gene object carries the canonical name.
     */
    private String extractPrimaryGeneName(List<Gene> genes) {
        if (genes == null || genes.isEmpty()) return null;
        var primary = genes.getFirst();
        return primary.geneName() != null ? primary.geneName().value() : null;
    }


    // ── Organism helpers ──────────────────────────────────────────────────────

    /**
     * Returns a safe non-null placeholder organism when the source organism is absent.
     * Should not normally occur for well-formed UniProt entries.
     */
    private Organism safeOrganism(UniProtEntry src) {
        return src.organism() != null
                ? src.organism()
                : new Organism("Unknown", null, 0, List.of());
    }

    private String[] lineageArray(Organism organism) {
        if (organism == null || organism.lineage() == null) return new String[0];
        return organism.lineage().toArray(String[]::new);
    }

    // ── Keywords ──────────────────────────────────────────────────────────────

    /**
     * Creates transient {@link Keyword} entities. The persistence layer must resolve duplicates
     * via a find-or-create (upsert) strategy before flushing.
     */
    private List<Keyword> mapKeywords(
            List<com.bioinformatics.common.uniprot.dto.Keyword> keywords) {
        if (keywords == null) return new ArrayList<>();
        return keywords.stream()
                .filter(k -> k.name() != null)
                .map(k -> Keyword.builder().name(k.name()).build())
                .collect(Collectors.toCollection(ArrayList::new));
    }

    // ── Features ──────────────────────────────────────────────────────────────

    private Set<ProteinFeature> mapFeatures(List<Feature> features, ProteinEntry protein) {
        if (features == null) return new HashSet<>();
        return features.stream()
                .filter(f -> f.type() != null)
                .map(f -> toProteinFeature(f, protein))
                .collect(Collectors.toCollection(HashSet::new));
    }

    private ProteinFeature toProteinFeature(Feature src, ProteinEntry protein) {
        Integer startPos = null;
        Integer endPos = null;
        if (src.location() != null) {
            if (src.location().start() != null) startPos = src.location().start().value();
            if (src.location().end() != null) endPos = src.location().end().value();
        }
        return ProteinFeature.builder()
                .protein(protein)
                .featureType(FeatureTypeCodes.fromName(src.type()))
                .startPos(startPos)
                .endPos(endPos)
                .note(featureNote(src))
                .featureId(StringUtils.hasText(src.featureId()) ? src.featureId() : null)
                .evidence(joinEvidences(src.evidences()))
                .build();
    }

    // ── GO Terms (from cross-references where database = "GO") ────────────────

    private Set<GoTerm> mapGoTerms(List<UniProtKBCrossReference> crossRefs) {
        if (crossRefs == null) return new HashSet<>();
        return crossRefs.stream()
                .filter(r -> GO_DATABASE.equals(r.database()))
                .map(this::toGoTerm)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private Map<String, String> mapGoEvidenceCodes(List<UniProtKBCrossReference> crossRefs) {
        var codes = new HashMap<String, String>();
        if (crossRefs == null) return codes;
        crossRefs.stream()
                .filter(r -> GO_DATABASE.equals(r.database()))
                .forEach(r -> {
                    var code = goEvidenceCodeOf(r);
                    if (code != null) codes.put(r.id(), code);
                });
        return codes;
    }

    /**
     * Extracts GO id, aspect, and description from a "GO" cross-reference.
     *
     * <p>Expected property format for key {@code "GoTerm"}: {@code "<aspect>:<description>"}
     * where aspect is {@code F} (Molecular Function), {@code P} (Biological Process),
     * or {@code C} (Cellular Component).
     */
    private GoTerm toGoTerm(UniProtKBCrossReference ref) {
        var data = extractCrossReferenceData(ref);
        return GoTerm.builder()
                .goId(ref.id())
                .aspect(data.aspect())
                .description(data.description())
                .build();
    }

    // ── Cross-references (non-GO) ─────────────────────────────────────────────

    private Set<CrossReference> mapCrossReferences(
            List<UniProtKBCrossReference> crossRefs,
            ProteinEntry protein) {
        if (crossRefs == null) return new HashSet<>();
        return crossRefs.stream()
                .filter(r -> !GO_DATABASE.equals(r.database()))
                .map(r -> toCrossReference(r, protein))
                .collect(Collectors.toCollection(HashSet::new));
    }

    private CrossReference toCrossReference(UniProtKBCrossReference src, ProteinEntry protein) {
        var data = extractCrossReferenceData(src);
        return CrossReference.builder()
                .protein(protein)
                .source(src.database())
                .identifier(src.id())
                .secondaryId(data.secondaryId())
                .tertiaryInfo(data.tertiaryInfo())
                .build();
    }

    // ── Comments ──────────────────────────────────────────────────────────────

    private Set<ProteinComment> mapComments(List<Comment> comments, ProteinEntry protein) {
        if (comments == null) return new HashSet<>();
        return comments.stream()
                .filter(c -> c.commentType() != null)
                .map(c -> toProteinComment(c, protein))
                .filter(pc -> !pc.getText().isBlank())
                .collect(Collectors.toCollection(HashSet::new));
    }

    private ProteinComment toProteinComment(Comment src, ProteinEntry protein) {
        return ProteinComment.builder()
                .protein(protein)
                .commentType(src.commentType())
                .text(extractCommentText(src))
                .build();
    }


    // ── Publications ──────────────────────────────────────────────────────────

    private Set<ProteinPublication> mapPublications(List<Reference> references, ProteinEntry protein) {
        if (references == null) return new HashSet<>();
        return references.stream()
                .map(r -> toProteinPublication(r, protein))
                .collect(Collectors.toCollection(HashSet::new));
    }

    private ProteinPublication toProteinPublication(Reference src, ProteinEntry protein) {
        var cit = src.citation();
        return ProteinPublication.builder()
                .protein(protein)
                .refNumber((short) src.referenceNumber())
                .pubmedId(extractCitationXref(cit, "PubMed"))
                .doi(extractCitationXref(cit, "DOI"))
                .authors(joinAuthors(cit))
                .title(cit != null ? cit.title() : null)
                .journal(cit != null ? cit.journal() : null)
                .build();
    }

    /**
     * Extract evidence level from 'proteinExistence' value
     * Format : Number:StringValue where Number Between 1 - 5
     * Example  "proteinExistence": "1: Evidence at protein level"
     *
     */
    public static short toEvidenceLevel(String proteinExistence) {
        if (proteinExistence == null || proteinExistence.trim().isBlank())
            throw new IllegalStateException("Evidence Level is not defined in UniprotKb");
        var values = proteinExistence.split(":");
        if (values.length != 2) {
            throw new IllegalStateException("Unknown Evidence Level : " + proteinExistence);
        }
        return Short.parseShort(values[0]);
    }


}

