package com.bioinformatics.importservice.uniprot.fileloader.processor;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the gene names from the {@code GN} lines of one entry, such as {@code Name=PLK4; Synonyms=SAK, STK18;}.
 *
 * <p>A protein can have several genes, separated by a line {@code and}. The first one gives the primary name. The
 * names of the others are stored as synonyms, like the remote import does.
 */
final class GeneLines {

    private GeneLines() {
    }

    record Names(String primary, List<String> synonyms, List<String> orfNames) {
    }

    static Names parse(List<String> lines) {
        String primary = null;
        var synonyms = new ArrayList<String>();
        var orfNames = new ArrayList<String>();
        var genes = splitGenes(lines);
        for (var i = 0; i < genes.size(); i++) {
            for (var part : WrappedLines.withoutEvidence(WrappedLines.join(genes.get(i))).split(";")) {
                var field = part.trim();
                if (field.startsWith("Name=")) {
                    var name = field.substring("Name=".length()).trim();
                    if (i == 0) {
                        primary = name;
                    } else {
                        synonyms.add(name);
                    }
                } else if (field.startsWith("Synonyms=")) {
                    synonyms.addAll(namesOf(field));
                } else if (field.startsWith("ORFNames=")) {
                    orfNames.addAll(namesOf(field));
                }
            }
        }
        return new Names(primary, synonyms, orfNames);
    }

    private static List<List<String>> splitGenes(List<String> lines) {
        var genes = new ArrayList<List<String>>();
        genes.add(new ArrayList<>());
        for (var line : lines) {
            if ("and".equals(line)) {
                genes.add(new ArrayList<>());
            } else {
                genes.getLast().add(line);
            }
        }
        return genes;
    }

    private static List<String> namesOf(String field) {
        return List.of(field.substring(field.indexOf('=') + 1).trim().split(",\\s+"));
    }
}
