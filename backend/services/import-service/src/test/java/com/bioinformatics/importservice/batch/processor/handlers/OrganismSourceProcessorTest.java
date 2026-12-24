package com.bioinformatics.importservice.batch.processor.handlers;

import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import com.bioinformatics.importservice.uniprot.fileloader.processor.handler.OrganismSourceProcessor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OrganismSourceProcessorTest {

    /** The lines are separated by {@code #}. The expected names are what the UniProt API returns for such lines. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Homo sapiens.                                            | Homo sapiens                                       |",
            "Homo sapiens (Human).                                    | Homo sapiens                                       | Human",
            "Danio rerio (Zebrafish) (Brachydanio rerio).             | Danio rerio                                        | Zebrafish",
            "Escherichia coli (strain K12).                           | Escherichia coli (strain K12)                      |",
            "Dengue virus type 2 (strain Tonga/1974) (DENV-2).        | Dengue virus type 2 (strain Tonga/1974)            | DENV-2",
            "Phage phiX174 (Isolate Sanger) (Bacteriophage phi-X174). | Phage phiX174                                      | Isolate Sanger",
            "Virus A (strain A/Goose/1 genotype Gs/Gd (x)) (FLU).     | Virus A (strain A/Goose/1 genotype Gs/Gd (x))      | FLU",
            "Haloferax volcanii (strain ATCC 29605 /#DSM 3757).       | Haloferax volcanii (strain ATCC 29605 / DSM 3757)  |"})
    void separatesTheScientificNameFromTheCommonName(String lines, String name, String commonName) {
        var entry = read(lines.split("#"));

        assertThat(entry).extracting(ProteinEntry::getOrganismName, ProteinEntry::getOrganismCommonName)
                .containsExactly(name, commonName);
    }

    private static ProteinEntry read(String... lines) {
        var processor = new OrganismSourceProcessor();
        var context = new ProteinParsingContext();
        context.getEntryBuilder().accession("P12345").entryName("TEST_HUMAN");
        for (var line : lines) processor.process(line, context);
        return context.build(List.of());
    }
}
