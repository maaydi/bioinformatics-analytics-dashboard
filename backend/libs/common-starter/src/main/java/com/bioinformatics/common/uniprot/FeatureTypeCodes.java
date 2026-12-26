package com.bioinformatics.common.uniprot;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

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

    /** Names of the UniProt search page that differ from the names of the UniProt API. */
    private static final Map<String, Set<String>> CODES_BY_SEARCH_NAME = Map.of(
            "Other", Set.of("SITE"),
            "Signal Peptide", Set.of("SIGNAL"),
            "Transit Peptide", Set.of("TRANSIT"),
            "Non-adjacent residue", Set.of("NON_CONS"),
            "Coiled-coil", Set.of("COILED"),
            // The page has three groups named "Any": sites, secondary structure, and natural variations
            "Any", Set.of("ACT_SITE", "BINDING", "SITE", "HELIX", "STRAND", "TURN", "VARIANT", "VAR_SEQ"),
            "Any molecule processing", Set.of("CHAIN", "INIT_MET", "PEPTIDE", "PROPEP", "SIGNAL", "TRANSIT"),
            "Sequence features", Set.of(
                    "CONFLICT", "NON_CONS", "NON_STD", "NON_TER", "UNSURE", "VARIANT", "VAR_SEQ"));

    private static final Map<String, Set<String>> CODES_BY_FILTER = codesByFilter();

    private FeatureTypeCodes() {
    }

    /** Returns the code for a name of the UniProt API, or the name itself when UniProt adds a new type. */
    public static String fromName(String name) {
        return CODES_BY_NAME.getOrDefault(name, name);
    }

    /**
     * Returns the stored codes for a feature filter: a code, or a name of the UniProt search page such as
     * {@code Modified residue [FT]}. A group of that page, such as {@code Any}, gives several codes. An unknown value
     * is returned as it is, because {@link #fromName} stores new types under their name.
     */
    public static Set<String> fromFilter(String type) {
        var name = type.trim();
        return CODES_BY_FILTER.getOrDefault(name.replace(" [FT]", ""), Set.of(name));
    }

    private static Map<String, Set<String>> codesByFilter() {
        var codes = new TreeMap<String, Set<String>>(String.CASE_INSENSITIVE_ORDER);
        CODES_BY_NAME.forEach((name, code) -> {
            codes.put(name, Set.of(code));
            codes.put(code, Set.of(code));
        });
        codes.putAll(CODES_BY_SEARCH_NAME);
        return codes;
    }
}
