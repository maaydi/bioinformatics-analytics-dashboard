package com.bioinformatics.importservice.batch.processor.handlers;

import com.bioinformatics.common.exception.MalformedFileException;
import com.bioinformatics.common.gene.entity.ProteinFeature;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import com.bioinformatics.importservice.uniprot.fileloader.processor.handler.FeatureTableProcessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

class FeatureTableProcessorTest {

    @Test
    void readsAFeatureWithItsNoteEvidenceAndId() {
        var feature = features(
                "DOMAIN          12..34",
                "/note=\"Protein kinase\"",
                "/evidence=\"ECO:0000255|PROSITE-ProRule:PRU00159\"",
                "/id=\"PRO_0000000001\"").getFirst();

        assertThat(feature).extracting(ProteinFeature::getFeatureType, ProteinFeature::getStartPos,
                        ProteinFeature::getEndPos, ProteinFeature::getNote, ProteinFeature::getEvidence,
                        ProteinFeature::getFeatureId)
                .containsExactly("DOMAIN", 12, 34, "Protein kinase", "ECO:0000255|PROSITE-ProRule:PRU00159",
                        "PRO_0000000001");
    }

    @ParameterizedTest
    @CsvSource({
            "524, 524, 524",
            "12..34, 12, 34",
            "O76039-1:923, 923, 923",
            "Q8N4C8-2:12..34, 12, 34",
            "<1..>30, 1, 30",
            "1..?, 1, ",
            "?..576, , 576",
            "?1433..2345, 1433, 2345",
            "?, , "})
    void readsEveryPositionFormat(String position, Integer start, Integer end) {
        assertThat(features("MOD_RES         " + position))
                .extracting(ProteinFeature::getStartPos, ProteinFeature::getEndPos)
                .containsExactly(tuple(start, end));
    }

    @Test
    void keepsTheNoteOfAFeatureAwayFromTheOneBeforeIt() {
        assertThat(features(
                "BINDING         18..26",
                "MOD_RES         27",
                "/note=\"N6-acetyllysine\""))
                .extracting(ProteinFeature::getFeatureType, ProteinFeature::getNote)
                .containsExactlyInAnyOrder(tuple("BINDING", null), tuple("MOD_RES", "N6-acetyllysine"));
    }

    @Test
    void joinsAValueWrappedOverSeveralLines() {
        var feature = features(
                "VARIANT         721..1044",
                "/note=\"Missing (in ROCHIS; no protein can be detected by",
                "Western blot in SRC-type Tyr-",
                "kinases)\"",
                "/evidence=\"ECO:0000269|PubMed:10064595,",
                "ECO:0007744|PubMed:19369195\"").getFirst();

        assertThat(feature.getNote()).isEqualTo(
                "Missing (in ROCHIS; no protein can be detected by Western blot in SRC-type Tyr-kinases)");
        assertThat(feature.getEvidence()).isEqualTo("ECO:0000269|PubMed:10064595, ECO:0007744|PubMed:19369195");
    }

    @Test
    void joinsAWrappedSequenceWithoutSpaces() {
        assertThat(features(
                "VAR_SEQ         201..300",
                "/note=\"ESFTFQVSTK",
                "SYPLCQ -> VSPCVAC",
                "GIQAALS (in isoform 2)\"").getFirst().getNote())
                .isEqualTo("ESFTFQVSTKSYPLCQ -> VSPCVACGIQAALS (in isoform 2)");
    }

    @Test
    void keepsEqualsSignsSlashesAndQuotesInsideANote() {
        assertThat(features(
                "MUTAGEN         10",
                "/note=\"K->R: Km=5 uM; loses \"\"proofreading\"\"",
                "/id=not a qualifier\"").getFirst().getNote())
                .isEqualTo("K->R: Km=5 uM; loses \"proofreading\" /id=not a qualifier");
    }

    @Test
    void rejectsALineThatIsNotAFeature() {
        assertThatThrownBy(() -> features("MOD_RES         twelve")).isInstanceOf(MalformedFileException.class);
    }

    private static List<ProteinFeature> features(String... lines) {
        var processor = new FeatureTableProcessor();
        var context = new ProteinParsingContext();
        context.getEntryBuilder().accession("P12345").entryName("TEST_HUMAN");
        for (var line : lines) processor.process(line, context);
        return List.copyOf(context.build(List.of()).getFeatures());
    }
}
