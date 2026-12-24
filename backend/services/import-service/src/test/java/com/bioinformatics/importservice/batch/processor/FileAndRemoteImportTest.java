package com.bioinformatics.importservice.batch.processor;

import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.common.uniprot.dto.UniProtEntry;
import com.bioinformatics.common.uniprot.mapper.UniProtEntryMapper;
import com.bioinformatics.importservice.uniprot.fileloader.processor.LineProcessorRegistry;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import com.bioinformatics.importservice.uniprot.fileloader.processor.handler.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Reads the same protein from a {@code .dat} file and from the UniProt API, which must give the same values. */
class FileAndRemoteImportTest {

    private static final String DAT = """
            ID   TEST_HUMAN              Reviewed;         900 AA.
            DE   RecName: Full=Test kinase 4 {ECO:0000303|PubMed:1};
            DE            Short=TK4;
            DE            Short=TK-4;
            DE            EC=2.7.11.1 {ECO:0000269|PubMed:2, ECO:0000305};
            DE            EC=2.7.12.1;
            DE   AltName: Full=Other name;
            DE   Contains:
            DE     RecName: Full=Test kinase 4 37kDa subunit;
            GN   Name=TK4 {ECO:0000312|HGNC:HGNC:1}; Synonyms=SAK, STK18;
            GN   and
            GN   Name=TK5; ORFNames=orf5;
            OS   Homo sapiens (Human).
            OX   NCBI_TaxID=9606;
            FT   CHAIN           1..?
            FT                   /note="Test kinase 4"
            FT                   /id="PRO_1"
            FT   DOMAIN          12..34
            FT                   /note="Protein kinase"
            FT                   /evidence="ECO:0000255|PROSITE-ProRule:PRU00159"
            FT   MOD_RES         50
            FT                   /note="Phosphotyrosine; by SRC-type Tyr-
            FT                   kinases"
            FT                   /evidence="ECO:0000269|PubMed:1, ECO:0000305|Ref.2"
            FT   VAR_SEQ         60..70
            FT                   /note="Missing (in isoform 2)"
            FT                   /evidence="ECO:0000305"
            FT   VARIANT         80
            FT                   /note="R -> C, H (in dbSNP:rs1)"
            FT                   /id="VAR_1"
            FT   MUTAGEN         81
            FT                   /note="K->A,R: Loss of activity."
            FT   CONFLICT        82
            FT                   /note="A -> V"
            """;

    private static final String JSON = """
            {"entryType": "UniProtKB reviewed (Swiss-Prot)", "primaryAccession": "P12345", "uniProtkbId": "TEST_HUMAN",
             "proteinExistence": "1: Evidence at protein level",
             "organism": {"scientificName": "Homo sapiens", "commonName": "Human", "taxonId": 9606, "lineage": []},
             "sequence": {"value": "MKTA", "length": 900, "molWeight": 500},
             "proteinDescription": {
               "recommendedName": {
                 "fullName": {"value": "Test kinase 4"},
                 "shortNames": [{"value": "TK4"}, {"value": "TK-4"}],
                 "ecNumbers": [{"value": "2.7.11.1"}, {"value": "2.7.12.1"}]},
               "alternativeNames": [{"fullName": {"value": "Other name"}}],
               "contains": [{"recommendedName": {"fullName": {"value": "Test kinase 4 37kDa subunit"}}}]},
             "genes": [
               {"geneName": {"value": "TK4"}, "synonyms": [{"value": "SAK"}, {"value": "STK18"}]},
               {"geneName": {"value": "TK5"}, "orfNames": [{"value": "orf5"}]}],
             "features": [
               {"type": "Chain", "description": "Test kinase 4", "featureId": "PRO_1",
                "location": {"start": {"value": 1, "modifier": "EXACT"}, "end": {"value": null, "modifier": "UNKNOWN"}}},
               {"type": "Domain", "description": "Protein kinase", "featureId": "",
                "location": {"start": {"value": 12, "modifier": "EXACT"}, "end": {"value": 34, "modifier": "EXACT"}},
                "evidences": [{"evidenceCode": "ECO:0000255", "source": "PROSITE-ProRule", "id": "PRU00159"}]},
               {"type": "Modified residue", "description": "Phosphotyrosine; by SRC-type Tyr-kinases",
                "location": {"start": {"value": 50, "modifier": "EXACT"}, "end": {"value": 50, "modifier": "EXACT"}},
                "evidences": [{"evidenceCode": "ECO:0000269", "source": "PubMed", "id": "1"},
                              {"evidenceCode": "ECO:0000305", "source": "Reference", "id": "Ref.2"}]},
               {"type": "Alternative sequence", "description": "in isoform 2", "alternativeSequence": {},
                "location": {"start": {"value": 60, "modifier": "EXACT"}, "end": {"value": 70, "modifier": "EXACT"}},
                "evidences": [{"evidenceCode": "ECO:0000305"}]},
               {"type": "Natural variant", "description": "in dbSNP:rs1", "featureId": "VAR_1",
                "location": {"start": {"value": 80, "modifier": "EXACT"}, "end": {"value": 80, "modifier": "EXACT"}},
                "alternativeSequence": {"originalSequence": "R", "alternativeSequences": ["C", "H"]}},
               {"type": "Mutagenesis", "description": "Loss of activity.",
                "location": {"start": {"value": 81, "modifier": "EXACT"}, "end": {"value": 81, "modifier": "EXACT"}},
                "alternativeSequence": {"originalSequence": "K", "alternativeSequences": ["A", "R"]}},
               {"type": "Sequence conflict", "description": "",
                "location": {"start": {"value": 82, "modifier": "EXACT"}, "end": {"value": 82, "modifier": "EXACT"}},
                "alternativeSequence": {"originalSequence": "A", "alternativeSequences": ["V"]}}]}
            """;

    @Test
    void bothImportsGiveTheSameNamesAndOrganism() {
        for (var entry : List.of(fromFile(), fromApi())) {
            assertThat(entry).extracting(ProteinEntry::getProteinFullName, ProteinEntry::getProteinShortName,
                            ProteinEntry::getProteinEcNumber, ProteinEntry::getGeneNamePrimary,
                            ProteinEntry::getOrganismName, ProteinEntry::getOrganismCommonName, ProteinEntry::getTaxid)
                    .containsExactly("Test kinase 4", "TK4", "2.7.11.1", "TK4", "Homo sapiens", "Human", 9606);
            assertThat(entry.getGeneNameSynonyms()).containsExactly("SAK", "STK18", "TK5");
            assertThat(entry.getGeneOrfNames()).containsExactly("orf5");
        }
    }

    @Test
    void bothImportsGiveTheSameFeatures() {
        var expected = List.of(
                "CHAIN|1|null|Test kinase 4|PRO_1|null",
                "CONFLICT|82|82|A -> V|null|null",
                "DOMAIN|12|34|Protein kinase|null|ECO:0000255|PROSITE-ProRule:PRU00159",
                "MOD_RES|50|50|Phosphotyrosine; by SRC-type Tyr-kinases|null|ECO:0000269|PubMed:1, ECO:0000305|Ref.2",
                "MUTAGEN|81|81|K->A,R: Loss of activity.|null|null",
                "VARIANT|80|80|R -> C, H (in dbSNP:rs1)|VAR_1|null",
                "VAR_SEQ|60|70|Missing (in isoform 2)|null|ECO:0000305");

        assertThat(features(fromFile())).isEqualTo(expected);
        assertThat(features(fromApi())).isEqualTo(expected);
    }

    private static List<String> features(ProteinEntry entry) {
        return entry.getFeatures().stream()
                .map(f -> "%s|%s|%s|%s|%s|%s".formatted(f.getFeatureType(), f.getStartPos(), f.getEndPos(), f.getNote(),
                        f.getFeatureId(), f.getEvidence()))
                .sorted().toList();
    }

    private static ProteinEntry fromFile() {
        var registry = new LineProcessorRegistry(List.of(new IdentificationProcessor(), new DescriptionProcessor(),
                new GeneNameProcessor(), new OrganismSourceProcessor(), new TaxonomyIdProcessor(), new FeatureTableProcessor()));
        var context = new ProteinParsingContext();
        context.getEntryBuilder().accession("P12345");
        DAT.lines().forEach(line -> registry.process(line, context));
        return context.build(List.of());
    }

    private static ProteinEntry fromApi() {
        // Same settings as the client that calls the API.
        var json = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .build();
        return new UniProtEntryMapper().toProteinEntry(json.readValue(JSON, UniProtEntry.class));
    }
}
