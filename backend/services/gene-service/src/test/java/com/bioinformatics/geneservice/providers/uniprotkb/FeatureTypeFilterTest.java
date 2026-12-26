package com.bioinformatics.geneservice.providers.uniprotkb;

import com.bioinformatics.geneservice.providers.uniprotkb.dto.searchfield.SearchField;
import com.bioinformatics.geneservice.providers.uniprotkb.gene.specification.GeneSpecification;
import com.bioinformatics.geneservice.providers.uniprotkb.service.SearchFieldRestService;
import com.bioinformatics.geneservice.providers.uniprotkb.service.UniProtSearchFieldService;
import com.bioinformatics.geneservice.providers.uniprotkb.suggest.FeatureTypeUniprotApiSuggestion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.ResponseEntity;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Uses a short version of the real UniProt list of search fields, which also has groups without feature fields. */
class FeatureTypeFilterTest {

    private static final String SEARCH_FIELDS = """
            [{"label": "Web Resources", "itemType": "sibling_group", "siblings": [{"term": "cc_webresource"}]},
             {"label": "Function", "itemType": "group", "items": [
               {"label": "Pathway", "itemType": "sibling_group", "siblings": [{"term": "cc_pathway"}]},
               {"label": "Sites", "itemType": "group", "items": [
                 {"label": "Other", "itemType": "sibling_group",
                  "siblings": [{"term": "ft_site"}, {"term": "ft_site_exp"}]}]},
               {"label": "Modified residue [FT]", "itemType": "sibling_group",
                "siblings": [{"term": "ft_mod_res"}, {"term": "ft_mod_res_exp"}]}]}]
            """;

    private final UniProtSearchFieldService searchFields = searchFields();

    @ParameterizedTest
    @CsvSource({
            "MOD_RES, (ft_mod_res:* OR ft_mod_res_exp:*)",
            "mod_res, (ft_mod_res:* OR ft_mod_res_exp:*)",
            "Modified residue [FT], (ft_mod_res:* OR ft_mod_res_exp:*)",
            "SITE, (ft_site:* OR ft_site_exp:*)"})
    void acceptsCatalogCodesAndUniProtNames(String type, String query) {
        assertThat(new GeneSpecification(searchFields).featureType(type)).hasValue(query);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MOD_RESIDUE", "Pathway"})
    void refusesATypeThatUniProtCannotFilterOn(String type) {
        var specification = new GeneSpecification(searchFields);

        assertThatThrownBy(() -> specification.featureType(type))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown feature type: " + type);
    }

    @Test
    void suggestsOnlyNamesThatCanBeFilteredOn() {
        assertThat(new FeatureTypeUniprotApiSuggestion(searchFields).suggest(""))
                .containsExactly("Other", "Modified residue [FT]");
    }

    private static UniProtSearchFieldService searchFields() {
        var rest = mock(SearchFieldRestService.class);
        var fields = JsonMapper.shared().readValue(SEARCH_FIELDS, new TypeReference<List<SearchField>>() {
        });
        when(rest.loadSearchFieldConfig()).thenReturn(ResponseEntity.ok(fields));
        return new UniProtSearchFieldService(rest);
    }
}
