package com.bioinformatics.common.uniprot;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class FeatureTypeCodesTest {

    @ParameterizedTest
    @CsvSource({
            "MOD_RES, MOD_RES",
            "mod_res, MOD_RES",
            "Modified residue, MOD_RES",
            "Modified residue [FT], MOD_RES",
            "' beta strand ', STRAND",
            // The search page names these differently from the UniProt API
            "Other, SITE",
            "Signal Peptide, SIGNAL",
            "Transit Peptide, TRANSIT",
            "Non-adjacent residue, NON_CONS",
            "Coiled-coil, COILED",
            // Groups of the search page
            "Any, ACT_SITE;BINDING;SITE;HELIX;STRAND;TURN;VARIANT;VAR_SEQ",
            "Any molecule processing, CHAIN;INIT_MET;PEPTIDE;PROPEP;SIGNAL;TRANSIT",
            "Sequence features [FT], CONFLICT;NON_CONS;NON_STD;NON_TER;UNSURE;VARIANT;VAR_SEQ",
            // A type that UniProt added later is stored under its name
            "New type, New type"})
    void translatesAFilterValueToTheStoredCodes(String filter, String codes) {
        assertThat(FeatureTypeCodes.fromFilter(filter)).containsExactlyInAnyOrder(codes.split(";"));
    }
}
