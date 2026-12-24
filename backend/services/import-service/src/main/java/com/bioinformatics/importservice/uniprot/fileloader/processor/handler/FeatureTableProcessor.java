package com.bioinformatics.importservice.uniprot.fileloader.processor.handler;

import com.bioinformatics.importservice.uniprot.fileloader.processor.LineProcessor;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import org.springframework.stereotype.Component;

/** Only collects the text. The lines of an entry are parsed together, because a feature and its values span several. */
@Component
public class FeatureTableProcessor implements LineProcessor {

    @Override
    public String getPrefix() {
        return "FT";
    }

    @Override
    public void process(String line, ProteinParsingContext context) {
        context.getFeatureLines().add(line);
    }
}
