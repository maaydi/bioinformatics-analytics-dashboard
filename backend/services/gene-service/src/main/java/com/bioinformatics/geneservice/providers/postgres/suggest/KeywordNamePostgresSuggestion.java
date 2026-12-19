package com.bioinformatics.geneservice.providers.postgres.suggest;

import com.bioinformatics.common.providers.postgres.AbstractPostgresProvider;
import com.bioinformatics.geneservice.catalog.repository.KeywordRepository;
import com.bioinformatics.geneservice.interfaces.suggest.SuggestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * PostgreSQL suggestion provider for keyword names.
 */
@Component
@RequiredArgsConstructor
public class KeywordNamePostgresSuggestion extends AbstractPostgresProvider implements SuggestionService {

    private final KeywordRepository repository;

    @Override
    public String field() {
        return "KeywordName";
    }

    @Override
    public List<String> suggest(String query) {
        return repository.findTop10ByNameContainingIgnoreCase(query);

    }


}