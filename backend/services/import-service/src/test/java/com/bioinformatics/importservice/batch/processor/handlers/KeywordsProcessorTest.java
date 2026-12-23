package com.bioinformatics.importservice.batch.processor.handlers;

import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import com.bioinformatics.importservice.uniprot.fileloader.processor.handler.KeywordsProcessor;
import com.bioinformatics.common.gene.entity.Keyword;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class KeywordsProcessorTest {

    @Test
    void collectsKeywords() {
        var p = new KeywordsProcessor();
        var ctx = new ProteinParsingContext();
        p.process("Kinase; Transferase; ", ctx);
        assertEquals(2, ctx.getKeywords().size());
    }

    @Test
    void removesAnEvidenceTag() {
        assertEquals(List.of("Kinase", "Transferase"),
                names("Kinase {ECO:0000256|ARBA:ARBA00022777}; Transferase."));
    }

    @Test
    void removesSeveralEvidenceTags() {
        assertEquals(List.of("Kinase", "Transferase"),
                names("Kinase {ECO:0000256|ARBA:ARBA00022777}; Transferase {ECO:0000313|EMBL:AAA1.1}."));
    }

    @Test
    void joinsAnEvidenceTagWrappedOverTwoLines() {
        assertEquals(List.of("ATP-binding", "Kinase"), names(
                "ATP-binding {ECO:0000256|ARBA:ARBA00022840,",
                "ECO:0000256|PROSITE-ProRule:PRU10141}; Kinase."));
    }

    @Test
    void joinsAKeywordWrappedOverTwoLines() {
        assertEquals(List.of("Alternative splicing", "Kinase"), names("Alternative", "splicing; Kinase."));
    }

    @Test
    void keepsEachKeywordOnce() {
        assertEquals(List.of("Kinase"), names("Kinase {ECO:0000256|A:B}; Kinase;", "Kinase."));
    }

    @Test
    void ignoresASemicolonInsideAnEvidenceTag() {
        assertEquals(List.of("Kinase"), names("Kinase {ECO:0000256|A:B; C:D}."));
    }

    private static List<String> names(String... lines) {
        var p = new KeywordsProcessor();
        var ctx = new ProteinParsingContext();
        for (var line : lines) {
            p.process(line, ctx);
        }
        return ctx.getKeywords().stream().map(Keyword::getName).sorted().toList();
    }
}
