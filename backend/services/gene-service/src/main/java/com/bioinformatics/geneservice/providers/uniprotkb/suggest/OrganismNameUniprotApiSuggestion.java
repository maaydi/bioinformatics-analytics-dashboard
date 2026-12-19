package com.bioinformatics.geneservice.providers.uniprotkb.suggest;

import com.bioinformatics.geneservice.interfaces.suggest.SuggestionService;
import com.bioinformatics.geneservice.providers.uniprotkb.AbstractUniprotKbProvider;
import com.bioinformatics.geneservice.providers.uniprotkb.dto.Suggestion;
import com.bioinformatics.geneservice.providers.uniprotkb.service.SuggesterRestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * uniprot API suggestion provider for organism names.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OrganismNameUniprotApiSuggestion extends AbstractUniprotKbProvider implements SuggestionService {
    private final SuggesterRestService suggesterRestService;

    @Override
    public String field() {
        return "OrganismName";
    }

    @Override
    public List<String> suggest(String query) {
        try {
            var result = suggesterRestService.searchAll("organism", query);
            if (result.hasBody() && result.getBody() != null) {
                return result.getBody().suggestions().stream()
                        .map(Suggestion::value)
                        .distinct()
                        .limit(10)
                        .toList();
            }

        } catch (Exception e) {
            log.warn("Error while searching for Organism names with query {} : {}", query, e.getMessage());
        }
        return new ArrayList<>();
    }


}
