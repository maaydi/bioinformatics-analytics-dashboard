package com.bioinformatics.importservice.uniprot.fileloader.processor.handler;

import com.bioinformatics.importservice.uniprot.fileloader.processor.LineProcessor;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import org.springframework.stereotype.Component;

/** Only collects the text. The lines of an entry are parsed together, because a name belongs to the block it is in. */
@Component
public class DescriptionProcessor implements LineProcessor {

    @Override
    public String getPrefix() {
        return "DE";
    }

    @Override
    public void process(String line, ProteinParsingContext context) {
        context.getDescriptionLines().add(line);
    }
}
