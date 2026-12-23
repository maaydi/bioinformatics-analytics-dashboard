package com.bioinformatics.geneservice.providers.uniprotkb.suggest;

import com.bioinformatics.geneservice.interfaces.suggest.SuggestionService;
import com.bioinformatics.geneservice.providers.uniprotkb.AbstractUniprotKbProvider;
import com.bioinformatics.geneservice.providers.uniprotkb.dto.UniProtLightEntry;
import com.bioinformatics.geneservice.providers.uniprotkb.service.UniprotKbRestService;
import com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto.FullName;
import com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto.ProteinDescription;
import com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto.RecommendedName;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

import static com.bioinformatics.geneservice.providers.uniprotkb.uniprot.UniprotMapperUtils.INACTIVE_ENTRY_TYPE;

/**
 * uniprot API suggestion provider for protein full names.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ProteinFullNameUniprotApiSuggestion extends AbstractUniprotKbProvider implements SuggestionService {

    private final UniprotKbRestService uniprotKbRestService;

    @Override
    public String field() {
        return "ProteinFullName";
    }

    @Override
    public List<String> suggest(String query) {
        try {
            var result = uniprotKbRestService.searchAll("((protein_name:%s*))".formatted(query), 50);
            if (result.hasBody() && result.getBody() != null) {
                return result.getBody().results().stream()
                        .filter(e -> !INACTIVE_ENTRY_TYPE.equalsIgnoreCase(e.entryType()))
                        .map(UniProtLightEntry::proteinDescription)
                        .map(ProteinDescription::recommendedName)
                        .map(RecommendedName::fullName)
                        .map(FullName::value)
                        .distinct()
                        .limit(10)
                        .toList();
            }

        } catch (Exception e) {
            log.warn("Error while searching for Protein full name with query {} : {}", query, e.getMessage());
        }
        return new ArrayList<>();
    }


}
