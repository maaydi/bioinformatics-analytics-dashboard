package com.bioinformatics.importservice.batch.processor.handlers;

import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import com.bioinformatics.importservice.uniprot.fileloader.processor.handler.DescriptionProcessor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DescriptionProcessorTest {

    @Test
    void readsTheFirstShortNameAndEcNumberOfTheRecommendedName() {
        assertNames(read(
                "RecName: Full=Tyrosine-protein kinase ABL1;",
                "Short=c-ABL;",
                "Short=p150;",
                "EC=2.7.10.2;",
                "EC=2.7.12.1;"), "Tyrosine-protein kinase ABL1", "c-ABL", "2.7.10.2");
    }

    @Test
    void removesEvidenceTagsAlsoWhenTheyWrap() {
        assertNames(read(
                "RecName: Full=Kalirin {ECO:0000250|UniProtKB:P97924};",
                "EC=2.7.1.159 {ECO:0000269|PubMed:11042108,",
                "ECO:0000269|PubMed:17616525};"), "Kalirin", null, "2.7.1.159");
    }

    @Test
    void ignoresAlternativeNamesAndTheNamesOfFragmentsAndDomains() {
        assertNames(read(
                "RecName: Full=Serine/threonine-protein kinase 4;",
                "AltName: Full=Mammalian STE20-like protein kinase 1;",
                "Short=MST-1;",
                "EC=1.1.1.1;",
                "Contains:",
                "RecName: Full=Serine/threonine-protein kinase 4 37kDa subunit;",
                "Short=MST1/N;",
                "EC=2.2.2.2;",
                "Flags: Precursor;"), "Serine/threonine-protein kinase 4", null, null);
    }

    private static void assertNames(ProteinEntry entry, String full, String shortName, String ec) {
        assertThat(entry).extracting(ProteinEntry::getProteinFullName, ProteinEntry::getProteinShortName,
                ProteinEntry::getProteinEcNumber).containsExactly(full, shortName, ec);
    }

    private static ProteinEntry read(String... lines) {
        var processor = new DescriptionProcessor();
        var context = new ProteinParsingContext();
        context.getEntryBuilder().accession("P12345").entryName("TEST_HUMAN");
        for (var line : lines) processor.process(line, context);
        return context.build(List.of());
    }
}
