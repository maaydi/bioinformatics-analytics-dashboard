package com.bioinformatics.importservice.uniprot.fileloader.processor;

import com.bioinformatics.common.exception.MalformedFileException;
import com.bioinformatics.common.gene.entity.ProteinFeature;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns the {@code FT} lines of one entry into features.
 *
 * <p>A feature starts with its type and position, followed by qualifiers such as {@code /note="..."}. A value in
 * quotes can continue on the next lines, so everything up to its closing quote belongs to it.
 */
final class FeatureLines {

    /**
     * Type and position: {@code MOD_RES 524}, {@code DOMAIN 12..34}, {@code CHAIN <1..?}. A position on another
     * isoform, {@code VARIANT O76039-1:923}, is stored without the isoform, like the remote import does.
     */
    private static final Pattern FEATURE = Pattern.compile(
            "([A-Z_]+)\\s+(?:[A-Z0-9-]+:)?(\\d+|[<>?]\\d*)(?:(\\.\\.)(\\d+|[<>?]\\d*))?");
    /** The sequences at the start of a note, as in {@code GK -> E (in isoform 2)}. */
    private static final Pattern SEQUENCE_CHANGE = Pattern.compile("^[A-Z ]+->[A-Z, ]+");
    private static final Pattern SPACE_IN_SEQUENCE = Pattern.compile("(?<=[A-Z]) (?=[A-Z])");

    private FeatureLines() {
    }

    static List<ProteinFeature> parse(List<String> lines) {
        var features = new ArrayList<ProteinFeature>();
        var remaining = lines.iterator();
        while (remaining.hasNext()) {
            var line = remaining.next();
            if (!line.startsWith("/")) {
                features.add(feature(line));
                continue;
            }
            var qualifier = new StringBuilder(line);
            while (hasOpenQuote(qualifier) && remaining.hasNext()) {
                WrappedLines.append(qualifier, remaining.next());
            }
            if (features.isEmpty()) {
                throw new MalformedFileException("Malformed Data: feature value without a feature: " + line);
            }
            addQualifier(features.getLast(), qualifier.toString());
        }
        return features;
    }

    private static ProteinFeature feature(String line) {
        var match = FEATURE.matcher(line);
        if (!match.matches()) {
            throw new MalformedFileException("Malformed Data: unknown feature line: " + line);
        }
        var start = position(match.group(2));
        var end = match.group(3) == null ? start : position(match.group(4));
        return ProteinFeature.builder().featureType(match.group(1)).startPos(start).endPos(end).build();
    }

    /** Returns {@code null} for an unknown position, {@code ?}. */
    private static Integer position(String text) {
        var digits = Character.isDigit(text.charAt(0)) ? text : text.substring(1);
        return digits.isEmpty() ? null : Integer.valueOf(digits);
    }

    /** A quote inside a value is written twice, so the value is complete when the number of quotes is even. */
    private static boolean hasOpenQuote(StringBuilder text) {
        return text.chars().filter(c -> c == '"').count() % 2 != 0;
    }

    private static void addQualifier(ProteinFeature feature, String qualifier) {
        var separator = qualifier.indexOf('=');
        if (separator < 0) {
            return;
        }
        var value = unquote(qualifier.substring(separator + 1));
        switch (qualifier.substring(1, separator)) {
            case "note" -> feature.setNote(joinSequences(value));
            case "evidence" -> feature.setEvidence(value);
            case "id" -> feature.setFeatureId(value);
            default -> {
                // Other values, such as /ligand, are not stored
            }
        }
    }

    private static String unquote(String value) {
        var quoted = value.length() > 1 && value.startsWith("\"") && value.endsWith("\"");
        return (quoted ? value.substring(1, value.length() - 1) : value).replace("\"\"", "\"");
    }

    /** A long sequence is wrapped anywhere, so the spaces from joining its lines are removed. */
    private static String joinSequences(String note) {
        return SEQUENCE_CHANGE.matcher(note)
                .replaceFirst(change -> SPACE_IN_SEQUENCE.matcher(change.group()).replaceAll(""));
    }
}
