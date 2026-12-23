package com.bioinformatics.importservice.uniprot.fileloader.processor;

import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.importservice.resolver.GoTermResolver;
import com.bioinformatics.importservice.resolver.KeywordResolver;
import lombok.AllArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.stereotype.Component;

@Component
@AllArgsConstructor
public class ProteinEntryItemProcessor implements ItemProcessor<String, ProteinEntry> {

    /**
     * Transforms raw UniProt record text into a {@link ProteinEntry} entity.
     *
     * <p>Performs parsing, basic validation and resolves related entities
     * (keywords, cross-references, publications, features) before returning
     * a ready-to-persist entity. Returns null to skip records (e.g. duplicates).
     */

    private final KeywordResolver keywordResolver;
    private final GoTermResolver goTermResolver;
    private final LineProcessorRegistry registry;

    @Override
    public @Nullable ProteinEntry process(@NonNull String item) {
        if (item.trim().isEmpty())
            return null;
        var context = new ProteinParsingContext();
        var lines = item.split("\n");
        for (var line : lines) {
            registry.process(line, context);
            if (context.isSkipEntry()) {
                return null;
            }
        }
        // Resolve keywords using the injected bean, keeping context strictly data
        var resolvedKeywords = keywordResolver.resolveKeywords(context.getKeywords());
        var entry = context.build(resolvedKeywords);
        // Replace the GO term stubs with persisted ones, like the remote import does
        entry.setGoTerms(goTermResolver.resolveGoTerms(entry.getGoTerms()));
        return entry;


    }


}