package com.bioinformatics.importservice.uniprot.fileloader.processor;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads the recommended name of the protein from the {@code DE} lines of one entry.
 *
 * <p>The lines form blocks: {@code RecName} with its full and short names and EC numbers, then {@code AltName}
 * and others. {@code Contains} and {@code Includes} describe fragments and domains, which have a
 * {@code RecName} of their own.
 */
final class DescriptionLines {

    private static final Pattern FRAGMENTS_AND_DOMAINS = Pattern.compile("(^|; ?)(Contains|Includes):");
    private static final Pattern BLOCK = Pattern.compile("(RecName|AltName|SubName|Flags): *");

    private DescriptionLines() {
    }

    /** The first value of each kind, which is the one UniProt prefers, or {@code null}. */
    record Names(String fullName, String shortName, String ecNumber) {
    }

    static Names parse(List<String> lines) {
        var text = WrappedLines.withoutEvidence(WrappedLines.join(lines));
        var description = FRAGMENTS_AND_DOMAINS.split(text, 2)[0];
        String fullName = null;
        String shortName = null;
        String ecNumber = null;
        var inRecommendedName = false;
        for (var part : description.split(";")) {
            var field = part.trim();
            var block = BLOCK.matcher(field);
            if (block.lookingAt()) {
                inRecommendedName = "RecName".equals(block.group(1));
                field = field.substring(block.end());
            }
            if (!inRecommendedName) {
                continue;
            }
            if (fullName == null) fullName = valueOf(field, "Full=");
            if (shortName == null) shortName = valueOf(field, "Short=");
            if (ecNumber == null) ecNumber = valueOf(field, "EC=");
        }
        return new Names(fullName, shortName, ecNumber);
    }

    private static String valueOf(String field, String key) {
        return field.startsWith(key) ? field.substring(key.length()).trim() : null;
    }
}
