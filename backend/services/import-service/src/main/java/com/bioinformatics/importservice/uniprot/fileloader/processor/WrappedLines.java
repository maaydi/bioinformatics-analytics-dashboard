package com.bioinformatics.importservice.uniprot.fileloader.processor;

import java.util.List;
import java.util.regex.Pattern;

/** Reads text that UniProt wrapped over several lines. */
final class WrappedLines {

    private static final Pattern EVIDENCE = Pattern.compile("\\s*\\{ECO:[^}]*}");

    private WrappedLines() {
    }

    static String join(List<String> lines) {
        var text = new StringBuilder();
        lines.forEach(line -> append(text, line));
        return text.toString();
    }

    /** Adds a line with a space, except after a word that was broken at {@code -} or {@code /}. */
    static void append(StringBuilder text, String line) {
        if (!text.isEmpty() && !endsInsideAWord(text)) {
            text.append(' ');
        }
        text.append(line);
    }

    /** Removes evidence tags such as <code>{ECO:0000269|PubMed:11042108}</code>. */
    static String withoutEvidence(String text) {
        return EVIDENCE.matcher(text).replaceAll("");
    }

    private static boolean endsInsideAWord(StringBuilder text) {
        var last = text.length() - 1;
        return last > 0 && (text.charAt(last) == '-' || text.charAt(last) == '/') && text.charAt(last - 1) != ' ';
    }
}
