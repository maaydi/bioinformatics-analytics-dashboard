package com.bioinformatics.importservice.batch.processor.handlers;

import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import com.bioinformatics.importservice.uniprot.fileloader.processor.handler.GeneNameProcessor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GeneNameProcessorTest {

    @Test
    void readsNamesOnOneLine() {
        var entry = read("Name=PLK4 {ECO:0000312|HGNC:HGNC:11397}; Synonyms=SAK, STK18; ORFNames=orf1, orf2;");

        assertThat(entry.getGeneNamePrimary()).isEqualTo("PLK4");
        assertThat(entry.getGeneNameSynonyms()).containsExactly("SAK", "STK18");
        assertThat(entry.getGeneOrfNames()).containsExactly("orf1", "orf2");
    }

    @Test
    void readsSynonymsWithEvidenceThatWraps() {
        var entry = read(
                "Name=CDK11B {ECO:0000303|PubMed:40858114, ECO:0000312|HGNC:HGNC:1729};",
                "Synonyms=CDC2L1 {ECO:0000303|PubMed:9750192}, CDK11, PITSLREA",
                "{ECO:0000303|PubMed:8195233};");

        assertThat(entry.getGeneNamePrimary()).isEqualTo("CDK11B");
        assertThat(entry.getGeneNameSynonyms()).containsExactly("CDC2L1", "CDK11", "PITSLREA");
    }

    @Test
    void keepsTheFirstGeneAsPrimaryAndTheOthersAsSynonyms() {
        var entry = read("Name=H4C1; Synonyms=H4/A;", "and", "Name=H4C2; Synonyms=H4/I;");

        assertThat(entry.getGeneNamePrimary()).isEqualTo("H4C1");
        assertThat(entry.getGeneNameSynonyms()).containsExactly("H4/A", "H4C2", "H4/I");
    }

    @Test
    void leavesTheNamesEmptyWithoutAGene() {
        var entry = read();

        assertThat(entry.getGeneNamePrimary()).isNull();
        assertThat(entry.getGeneNameSynonyms()).isNull();
        assertThat(entry.getGeneOrfNames()).isNull();
    }

    private static ProteinEntry read(String... lines) {
        var processor = new GeneNameProcessor();
        var context = new ProteinParsingContext();
        context.getEntryBuilder().accession("P12345").entryName("TEST_HUMAN");
        for (var line : lines) processor.process(line, context);
        return context.build(List.of());
    }
}
