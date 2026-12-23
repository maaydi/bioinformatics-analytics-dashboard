package com.bioinformatics.importservice.uniprot.fileloader.processor;

import com.bioinformatics.common.gene.entity.Keyword;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns the {@code KW} lines of one entry into keyword names.
 *
 * <p>UniProt can add evidence to a keyword, as in {@code Kinase {ECO:0000256|ARBA:ARBA00022777};}, and wraps
 * long lines, even inside that evidence. So the lines are joined first, the evidence is removed, and only then
 * is the text split at {@code ;}.
 */
final class KeywordLines {

    private static final Pattern EVIDENCE = Pattern.compile("\\{[^}]*}");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private KeywordLines() {
    }

    static List<Keyword> parse(List<String> lines) {
        var text = EVIDENCE.matcher(String.join(" ", lines)).replaceAll(" ");
        var names = new LinkedHashSet<String>();
        for (var part : text.split(";")) {
            var name = WHITESPACE.matcher(part).replaceAll(" ").trim();
            if (name.endsWith(".")) {
                name = name.substring(0, name.length() - 1).trim();
            }
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        var keywords = new ArrayList<Keyword>();
        names.forEach(name -> keywords.add(Keyword.builder().name(name).build()));
        return keywords;
    }
}
