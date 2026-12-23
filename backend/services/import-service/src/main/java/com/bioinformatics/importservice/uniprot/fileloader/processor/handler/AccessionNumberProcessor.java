package com.bioinformatics.importservice.uniprot.fileloader.processor.handler;

import com.bioinformatics.importservice.resolver.ProteinAccessionResolver;
import com.bioinformatics.importservice.uniprot.fileloader.processor.LineProcessor;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinParsingContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AccessionNumberProcessor implements LineProcessor {

    private final ProteinAccessionResolver accessionResolver;

    @Override
    public String getPrefix() {
        return "AC";
    }

    /**
     * Reads the primary accession: the first accession of the first {@code AC} line. An entry can have
     * several {@code AC} lines, and everything after that first accession is a secondary accession.
     */
    @Override
    public void process(String line, ProteinParsingContext context) {
        if (context.isAccessionRead()) {
            return;
        }
        context.setAccessionRead(true);
        var acc = line.split(";")[0].trim();
        if (accessionResolver.alreadyExists(acc)) {
            context.setSkipEntry(true);
        }
        context.getEntryBuilder().accession(acc);
    }
}
