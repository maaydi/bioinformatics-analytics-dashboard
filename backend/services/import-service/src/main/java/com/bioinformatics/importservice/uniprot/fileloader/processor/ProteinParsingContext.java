package com.bioinformatics.importservice.uniprot.fileloader.processor;

import com.bioinformatics.common.exception.MalformedFileException;
import com.bioinformatics.common.gene.entity.*;
import lombok.Data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Data
public class ProteinParsingContext {

    private final ProteinEntry.ProteinEntryBuilder entryBuilder = ProteinEntry.builder();

    private final StringBuilder sequenceBuilder = new StringBuilder();
    private final List<String> lineageAccum = new ArrayList<>();
    private final List<String> orfNames = new ArrayList<>();
    private final List<String> synonyms = new ArrayList<>();
    private final Set<HostOrganism> hostOrganisms = new HashSet<>();
    private final List<ProteinPublication.ProteinPublicationBuilder> pubBuilders = new ArrayList<>();
    private final List<ProteinComment.ProteinCommentBuilder> commBuilders = new ArrayList<>();
    private final Set<CrossReference> crossRefs = new HashSet<>();
    private final List<String> keywordLines = new ArrayList<>();
    /** GO terms of the entry by GO id, so that a term repeated in the file is kept once. */
    private final Map<String, GoTerm> goTerms = new LinkedHashMap<>();
    /** GO evidence code (for example {@code IEA}) by GO id. */
    private final Map<String, String> goEvidenceCodes = new HashMap<>();
    private final List<ProteinFeature.ProteinFeatureBuilder> featureBuilders = new ArrayList<>();

    private boolean inSequence = false;
    private boolean skipEntry = false;
    /** Set once the primary accession (first accession of the first {@code AC} line) has been read. */
    private boolean accessionRead = false;


    /**
     * The keywords of the entry, parsed from all its {@code KW} lines.
     */
    public List<Keyword> getKeywords() {
        return KeywordLines.parse(keywordLines);
    }

    public ProteinEntry build(List<Keyword> resolvedKeywords) {

        entryBuilder.sequence(sequenceBuilder.toString());
        entryBuilder.keywords(resolvedKeywords);
        if (!lineageAccum.isEmpty()) {
            entryBuilder.lineage(lineageAccum.toArray(new String[0]));
        }
        if (!orfNames.isEmpty()) {
            entryBuilder.geneOrfNames(orfNames.toArray(new String[0]));
        }
        if (!synonyms.isEmpty()) {
            entryBuilder.geneNameSynonyms(synonyms.toArray(new String[0]));
        }
        entryBuilder.goTerms(new HashSet<>(goTerms.values()));
        entryBuilder.goEvidenceCodes(new HashMap<>(goEvidenceCodes));
        entryBuilder.hostOrganisms(hostOrganisms);
        entryBuilder.features(
                featureBuilders
                        .stream()
                        .map(ProteinFeature.ProteinFeatureBuilder::build)
                        .collect(Collectors.toSet())
        );

        var entry = entryBuilder.build();

        // Assert Bi-directional relation for JPA-cascaded children
        entry.getHostOrganisms().forEach(e -> e.setProtein(entry));
        entry.getFeatures().forEach(e -> e.setProtein(entry));

        // Populate transient collections (writer will persist these and set protein reference)
        entry.getCrossReferences().addAll(crossRefs);
        entry.getComments().addAll(commBuilders.stream()
                .map(ProteinComment.ProteinCommentBuilder::build)
                .collect(Collectors.toSet()));
        entry.getPublications().addAll(pubBuilders.stream()
                .map(ProteinPublication.ProteinPublicationBuilder::build)
                .collect(Collectors.toSet()));

        if (entry.getAccession() == null || entry.getEntryName() == null) {
            throw new MalformedFileException("Malformed Data: Missing Accession or Entry Name");
        }

        return entry;
    }

}
