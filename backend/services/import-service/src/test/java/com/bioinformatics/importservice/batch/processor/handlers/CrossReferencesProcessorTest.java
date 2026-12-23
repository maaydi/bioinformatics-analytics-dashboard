package com.bioinformatics.importservice.batch.processor.handlers;

import com.bioinformatics.common.exception.MalformedFileException;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import com.bioinformatics.importservice.uniprot.fileloader.processor.handler.CrossReferencesProcessor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CrossReferencesProcessorTest {

    @Test
    void parsesCorrectly() {
        var p = new CrossReferencesProcessor();
        var ctx = new ProteinParsingContext();
        p.process("UniProtKB; P12345; Secondary; Info;", ctx);
        assertEquals(1, ctx.getCrossRefs().size());
        var cr = ctx.getCrossRefs().iterator().next();
        assertEquals("UniProtKB", cr.getSource());
        assertEquals("P12345", cr.getIdentifier());
        assertEquals("Secondary", cr.getSecondaryId());
        assertEquals("Info", cr.getTertiaryInfo());
    }

    @Test
    void storesAGoLineAsGoTermNotAsCrossReference() {
        var p = new CrossReferencesProcessor();
        var ctx = new ProteinParsingContext();

        p.process("GO; GO:0005524; F:ATP binding; IEA:InterPro.", ctx);

        assertTrue(ctx.getCrossRefs().isEmpty());
        assertEquals(1, ctx.getGoTerms().size());
        var term = ctx.getGoTerms().get("GO:0005524");
        assertEquals('F', term.getAspect());
        assertEquals("ATP binding", term.getDescription());
        assertEquals("IEA", ctx.getGoEvidenceCodes().get("GO:0005524"));
    }

    @Test
    void keepsAGoTermOnceWhenItsLineIsRepeated() {
        var p = new CrossReferencesProcessor();
        var ctx = new ProteinParsingContext();

        p.process("GO; GO:0005524; F:ATP binding; IEA:InterPro.", ctx);
        p.process("GO; GO:0005524; F:ATP binding; IDA:UniProtKB.", ctx);

        assertEquals(1, ctx.getGoTerms().size());
    }

    @Test
    void acceptsAGoLineWithoutEvidence() {
        var p = new CrossReferencesProcessor();
        var ctx = new ProteinParsingContext();

        p.process("GO; GO:0005524; F:ATP binding;", ctx);

        assertEquals(1, ctx.getGoTerms().size());
        assertNull(ctx.getGoEvidenceCodes().get("GO:0005524"));
    }

    @Test
    void rejectsAGoLineWithoutAnAspect() {
        var p = new CrossReferencesProcessor();

        assertThrows(MalformedFileException.class,
                () -> p.process("GO; GO:0005524; ATP binding; IEA:InterPro.", new ProteinParsingContext()));
    }
}
