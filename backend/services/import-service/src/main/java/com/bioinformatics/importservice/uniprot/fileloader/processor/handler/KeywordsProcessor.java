package com.bioinformatics.importservice.uniprot.fileloader.processor.handler;

import com.bioinformatics.importservice.uniprot.fileloader.processor.LineProcessor;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import org.springframework.stereotype.Component;

@Component
public class KeywordsProcessor implements LineProcessor {

    @Override
    public String getPrefix() {
        return "KW";
    }

    /**
     * Only collects the text. The lines of an entry are parsed together, because a keyword or its
     * evidence can continue on the next {@code KW} line.
     */
    @Override
    public void process(String line, ProteinParsingContext context) {
        context.getKeywordLines().add(line);
    }
}
