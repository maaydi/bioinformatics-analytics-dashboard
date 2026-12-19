package com.bioinformatics.geneservice.providers.postgres.suggest;

import com.bioinformatics.common.providers.postgres.AbstractPostgresProvider;
import com.bioinformatics.geneservice.catalog.repository.ProteinEntryRepository;
import com.bioinformatics.geneservice.interfaces.suggest.SuggestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * PostgreSQL suggestion provider for protein entry names.
 */
@Component
@RequiredArgsConstructor
public class EntryNamePostgresSuggestion extends AbstractPostgresProvider implements SuggestionService {

    private final ProteinEntryRepository repository;

    @Override
    public String field() {
        return "EntryName";
    }

    @Override
    public List<String> suggest(String query) {
        return repository.findTop10ByEntryNameContainingIgnoreCase(query);

    }


}