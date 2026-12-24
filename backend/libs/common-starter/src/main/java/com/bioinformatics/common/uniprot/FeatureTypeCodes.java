package com.bioinformatics.common.uniprot;

import java.util.Map;

import static java.util.Map.entry;

/**
 * The catalog stores the feature type codes of the UniProt text format, such as {@code MOD_RES}. The UniProt API
 * sends names instead, such as {@code Modified residue}.
 */
public final class FeatureTypeCodes {

    private static final Map<String, String> CODES_BY_NAME = Map.ofEntries(
            entry("Active site", "ACT_SITE"),
            entry("Alternative sequence", "VAR_SEQ"),
            entry("Beta strand", "STRAND"),
            entry("Binding site", "BINDING"),
            entry("Chain", "CHAIN"),
            entry("Coiled coil", "COILED"),
            entry("Compositional bias", "COMPBIAS"),
            entry("Cross-link", "CROSSLNK"),
            entry("Disulfide bond", "DISULFID"),
            entry("DNA binding", "DNA_BIND"),
            entry("Domain", "DOMAIN"),
            entry("Glycosylation", "CARBOHYD"),
            entry("Helix", "HELIX"),
            entry("Initiator methionine", "INIT_MET"),
            entry("Intramembrane", "INTRAMEM"),
            entry("Lipidation", "LIPID"),
            entry("Modified residue", "MOD_RES"),
            entry("Motif", "MOTIF"),
            entry("Mutagenesis", "MUTAGEN"),
            entry("Natural variant", "VARIANT"),
            entry("Non-adjacent residues", "NON_CONS"),
            entry("Non-standard residue", "NON_STD"),
            entry("Non-terminal residue", "NON_TER"),
            entry("Peptide", "PEPTIDE"),
            entry("Propeptide", "PROPEP"),
            entry("Region", "REGION"),
            entry("Repeat", "REPEAT"),
            entry("Sequence conflict", "CONFLICT"),
            entry("Sequence uncertainty", "UNSURE"),
            entry("Signal", "SIGNAL"),
            entry("Site", "SITE"),
            entry("Topological domain", "TOPO_DOM"),
            entry("Transit peptide", "TRANSIT"),
            entry("Transmembrane", "TRANSMEM"),
            entry("Turn", "TURN"),
            entry("Zinc finger", "ZN_FING"));

    private FeatureTypeCodes() {
    }

    /** Returns the code for a name of the UniProt API, or the name itself when UniProt adds a new type. */
    public static String fromName(String name) {
        return CODES_BY_NAME.getOrDefault(name, name);
    }
}
