package com.bioinformatics.importservice.uniprot.fileloader.processor;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads the organism from the {@code OS} lines of one entry, such as {@code Homo sapiens (Human).}
 *
 * <p>The groups in parentheses at the end are the common name, followed by synonyms. A strain or an isolate comes
 * before them and is part of the scientific name. This gives the same names as the UniProt API.
 */
final class OrganismLines {

    private static final Pattern PART_OF_NAME = Pattern.compile("(strain|isolate)\\b.*");

    private OrganismLines() {
    }

    record Organism(String name, String commonName) {
    }

    static Organism parse(List<String> lines) {
        var text = WrappedLines.join(lines);
        if (text.endsWith(".")) {
            text = text.substring(0, text.length() - 1);
        }
        var nameEnd = text.length();
        String commonName = null;
        for (var start = startOfLastGroup(text, nameEnd); start > 0; start = startOfLastGroup(text, nameEnd)) {
            var group = text.substring(start + 1, nameEnd - 1);
            if (PART_OF_NAME.matcher(group).matches()) {
                break;
            }
            commonName = group;
            nameEnd = start - 1;
        }
        return new Organism(nameEnd == 0 ? null : text.substring(0, nameEnd), commonName);
    }

    /** Returns where the group in parentheses that ends at {@code end} starts, or -1. Groups can be nested. */
    private static int startOfLastGroup(String text, int end) {
        if (end == 0 || text.charAt(end - 1) != ')') {
            return -1;
        }
        var depth = 0;
        for (var i = end - 1; i > 0; i--) {
            if (text.charAt(i) == ')') {
                depth++;
            } else if (text.charAt(i) == '(' && --depth == 0) {
                return text.charAt(i - 1) == ' ' ? i : -1;
            }
        }
        return -1;
    }
}
