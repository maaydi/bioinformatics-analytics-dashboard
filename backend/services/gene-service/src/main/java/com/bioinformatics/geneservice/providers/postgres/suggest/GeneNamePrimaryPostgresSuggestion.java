package com.bioinformatics.geneservice.providers.postgres.suggest;

import com.bioinformatics.common.providers.postgres.AbstractPostgresProvider;
import com.bioinformatics.geneservice.catalog.repository.ProteinEntryRepository;
import com.bioinformatics.geneservice.interfaces.suggest.SuggestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * PostgreSQL suggestion provider for primary gene names.
 */
@Component
@RequiredArgsConstructor
public class GeneNamePrimaryPostgresSuggestion extends AbstractPostgresProvider implements SuggestionService {

    private final ProteinEntryRepository repository;

    @Override
    public String field() {
        return "GeneNamePrimary";
    }

    @Override
    public List<String> suggest(String query) {
        return repository.findTop10ByGeneNamePrimaryContainingIgnoreCase(query);

    }


}