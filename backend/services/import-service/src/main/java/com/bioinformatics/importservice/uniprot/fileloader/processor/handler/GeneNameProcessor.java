package com.bioinformatics.importservice.uniprot.fileloader.processor.handler;

import com.bioinformatics.importservice.uniprot.fileloader.processor.LineProcessor;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import org.springframework.stereotype.Component;

/** Only collects the text. The lines of an entry are parsed together, because names and their evidence can wrap. */
@Component
public class GeneNameProcessor implements LineProcessor {

    @Override
    public String getPrefix() {
        return "GN";
    }

    @Override
    public void process(String line, ProteinParsingContext context) {
        context.getGeneLines().add(line);
    }
}
