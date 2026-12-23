package com.bioinformatics.common.uniprot;

import com.bioinformatics.common.gene.entity.GoTerm;
import com.bioinformatics.common.uniprot.dto.CrossReferenceProperty;
import com.bioinformatics.common.uniprot.dto.UniProtEntry;
import com.bioinformatics.common.uniprot.dto.UniProtKBCrossReference;
import com.bioinformatics.common.uniprot.mapper.UniProtEntryMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UniProtEntryMapperGoTermTest {

    private final UniProtEntryMapper mapper = new UniProtEntryMapper();

    @Test
    void keepsTheEvidenceCodeOfEachGoTerm() {
        var entry = mapper.toProteinEntry(entryWith(List.of(
                goReference("GO:0005524", "F:ATP binding", "IEA:InterPro"),
                goReference("GO:0004672", "F:protein kinase activity", "IDA:UniProtKB"),
                new UniProtKBCrossReference("Pfam", "PF00069", List.of(new CrossReferenceProperty("EntryName", "Pkinase")), null))));

        assertThat(entry.getGoTerms()).extracting(GoTerm::getGoId).containsExactlyInAnyOrder("GO:0005524", "GO:0004672");
        assertThat(entry.getGoEvidenceCodes())
                .containsOnly(org.assertj.core.api.Assertions.entry("GO:0005524", "IEA"),
                        org.assertj.core.api.Assertions.entry("GO:0004672", "IDA"));
    }

    @Test
    void leavesTheEvidenceCodeOutWhenUniProtSendsNone() {
        var reference = new UniProtKBCrossReference("GO", "GO:0005524",
                List.of(new CrossReferenceProperty("GoTerm", "F:ATP binding")), null);

        var entry = mapper.toProteinEntry(entryWith(List.of(reference)));

        assertThat(entry.getGoTerms()).hasSize(1);
        assertThat(entry.getGoEvidenceCodes()).isEmpty();
    }

    @Test
    void takesTheCodeBeforeTheSourceAndIgnoresValuesThatDoNotFitTheColumn() {
        assertThat(UniprotMapperUtils.goEvidenceCode("IEA:InterPro")).isEqualTo("IEA");
        assertThat(UniprotMapperUtils.goEvidenceCode(" IDA ")).isEqualTo("IDA");
        assertThat(UniprotMapperUtils.goEvidenceCode(null)).isNull();
        assertThat(UniprotMapperUtils.goEvidenceCode(" ")).isNull();
        assertThat(UniprotMapperUtils.goEvidenceCode("AVERYLONGEVIDENCECODE:x")).isNull();
    }

    private static UniProtKBCrossReference goReference(String id, String term, String evidence) {
        return new UniProtKBCrossReference("GO", id,
                List.of(new CrossReferenceProperty("GoTerm", term), new CrossReferenceProperty("GoEvidenceType", evidence)),
                null);
    }

    private static UniProtEntry entryWith(List<UniProtKBCrossReference> references) {
        return new UniProtEntry("UniProtKB reviewed (Swiss-Prot)", "P12345", "TEST_HUMAN", null, 0, null,
                "1: Evidence at protein level", null, null, null, null, null, null, references, null, null);
    }
}
