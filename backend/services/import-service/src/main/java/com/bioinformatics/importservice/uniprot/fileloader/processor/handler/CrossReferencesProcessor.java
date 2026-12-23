package com.bioinformatics.importservice.uniprot.fileloader.processor.handler;

import com.bioinformatics.common.exception.MalformedFileException;
import com.bioinformatics.common.gene.entity.CrossReference;
import com.bioinformatics.common.gene.entity.GoTerm;
import com.bioinformatics.common.uniprot.UniprotMapperUtils;
import com.bioinformatics.importservice.uniprot.fileloader.processor.LineProcessor;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import org.springframework.stereotype.Component;

@Component
public class CrossReferencesProcessor implements LineProcessor {

    @Override
    public String getPrefix() {
        return "DR";
    }

    /**
     * Reads one {@code DR} line. A {@code GO} line becomes a GO term of the protein, not a cross-reference,
     * so that file and remote imports of the same protein give the same result.
     */
    @Override
    public void process(String line, ProteinParsingContext context) {
        var items = line.split(";");
        if (items.length >= 2 && "GO".equals(items[0].trim())) {
            addGoTerm(items, context);
        } else if (items.length >= 2) {
            var cross = CrossReference.builder()
                    .source(cleanStr(items[0]))
                    .identifier(cleanStr(items[1]))
                    .secondaryId(cleanStr(items.length > 2 ? items[2] : ""))
                    .tertiaryInfo(cleanStr(items.length > 3 ? items[3] : ""))
                    .build();
            context.getCrossRefs().add(cross);
        }
    }

    /**
     * {@code GO; GO:0005524; F:ATP binding; IEA:InterPro.} gives the term {@code GO:0005524}, aspect
     * {@code F}, description {@code ATP binding}, and evidence code {@code IEA}.
     */
    private void addGoTerm(String[] items, ProteinParsingContext context) {
        var goId = items[1].trim();
        var term = items.length > 2 ? cleanStr(items[2]) : "";
        var colon = term.indexOf(':');
        var aspect = colon == 1 ? term.charAt(0) : ' ';
        if (goId.isEmpty() || "PFC".indexOf(aspect) < 0) {
            throw new MalformedFileException("Malformed Data: GO line without a GO id or aspect: " + String.join(";", items));
        }
        context.getGoTerms().putIfAbsent(goId, GoTerm.builder()
                .goId(goId)
                .aspect(aspect)
                .description(term.substring(colon + 1).trim())
                .build());
        var code = UniprotMapperUtils.goEvidenceCode(items.length > 3 ? cleanStr(items[3]) : null);
        if (code != null) {
            context.getGoEvidenceCodes().putIfAbsent(goId, code);
        }
    }
}
