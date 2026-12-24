package com.bioinformatics.importservice.uniprot.fileloader.processor.handler;

import com.bioinformatics.importservice.uniprot.fileloader.processor.LineProcessor;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import org.springframework.stereotype.Component;

/** Only collects the text. The lines of an entry are parsed together, because a long name wraps. */
@Component
public class OrganismSourceProcessor implements LineProcessor {

    @Override
    public String getPrefix() {
        return "OS";
    }

    @Override
    public void process(String line, ProteinParsingContext context) {
        context.getOrganismLines().add(line);
    }
}
