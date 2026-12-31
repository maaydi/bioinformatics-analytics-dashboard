package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.geneservice.catalog.entity.GoTerm;
import com.bioinformatics.geneservice.catalog.entity.Keyword;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.repository.GoTermRepository;
import com.bioinformatics.geneservice.catalog.repository.KeywordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.bioinformatics.shared.models.db.DbSchema.GENES_SCHEMA;

/**
 * Replaces the new keywords and GO terms of merged entries by the rows that all proteins share.
 *
 * <p>The locks of a chunk are per accession, so chunks with different proteins can add the same term at the same
 * time. Missing rows are therefore inserted with {@code ON CONFLICT DO NOTHING}, keywords before GO terms and each in
 * name order, so that two chunks wait for each other instead of failing. Reading the rows back afterwards also finds
 * those of the other chunk.
 */
@Component
@RequiredArgsConstructor
public class SharedTermResolver {

    // NOT EXISTS keeps stored names from using up sequence values, which come in steps of 500
    private static final String INSERT_KEYWORDS = """
            INSERT INTO %1$s.keyword (name)
            SELECT t.name FROM unnest(?) AS t (name)
            WHERE NOT EXISTS (SELECT 1 FROM %1$s.keyword k WHERE k.name = t.name)
            ORDER BY t.name
            ON CONFLICT (name) DO NOTHING
            """.formatted(GENES_SCHEMA);

    private static final String INSERT_GO_TERMS = """
            INSERT INTO %1$s.go_term (go_id, aspect, description)
            SELECT t.go_id, t.aspect, t.description FROM unnest(?, ?, ?) AS t (go_id, aspect, description)
            WHERE NOT EXISTS (SELECT 1 FROM %1$s.go_term g WHERE g.go_id = t.go_id)
            ORDER BY t.go_id
            ON CONFLICT (go_id) DO NOTHING
            """.formatted(GENES_SCHEMA);

    private final KeywordRepository keywordRepository;
    private final GoTermRepository goTermRepository;
    private final JdbcTemplate jdbcTemplate;

    /**
     * @return those of the given GO ids that the catalog has
     */
    public Set<String> storedGoIds(Set<String> goIds) {
        if (goIds.isEmpty()) {
            return Set.of();
        }
        return goTermRepository.findAllByGoIdIn(goIds).stream().map(GoTerm::getGoId).collect(Collectors.toSet());
    }

    /**
     * Links the shared rows for all new terms of the entries. The new terms are detached from every entry before the
     * first query, because a query can flush, and flushing an entry that still holds an unsaved term fails.
     */
    public void link(Collection<ProteinEntry> entries) {
        var keywordNames = new TreeSet<String>();
        var goTerms = new TreeMap<String, GoTerm>();
        var links = new ArrayList<NewLinks>();
        for (var entry : entries) {
            var newKeywords = entry.getKeywords().stream().filter(keyword -> keyword.getId() == null).toList();
            var newGoTerms = entry.getGoTerms().stream().filter(term -> term.getId() == null).toList();
            if (!newKeywords.isEmpty()) {
                entry.getKeywords().removeIf(keyword -> keyword.getId() == null);
                newKeywords.forEach(keyword -> keywordNames.add(keyword.getName()));
            }
            if (!newGoTerms.isEmpty()) {
                entry.getGoTerms().removeIf(term -> term.getId() == null);
                newGoTerms.forEach(term -> goTerms.merge(term.getGoId(), term, SharedTermResolver::preferLast));
            }
            links.add(new NewLinks(entry,
                    newKeywords.stream().map(Keyword::getName).toList(),
                    newGoTerms.stream().map(GoTerm::getGoId).toList()));
        }

        insertMissing(keywordNames, goTerms.values());
        var storedKeywords = readKeywords(keywordNames);
        var storedGoTerms = readGoTerms(goTerms);
        for (var link : links) {
            link.keywordNames().forEach(name -> link.entry().getKeywords().add(storedKeywords.get(name)));
            link.goIds().forEach(goId -> link.entry().getGoTerms().add(storedGoTerms.get(goId)));
        }
    }

    private void insertMissing(Collection<String> keywordNames, Collection<GoTerm> goTerms) {
        if (!keywordNames.isEmpty()) {
            insert(INSERT_KEYWORDS, keywordNames.toArray());
        }
        if (!goTerms.isEmpty()) {
            insert(INSERT_GO_TERMS,
                    goTerms.stream().map(GoTerm::getGoId).toArray(),
                    goTerms.stream().map(term -> term.getAspect() == null ? null : term.getAspect().toString()).toArray(),
                    goTerms.stream().map(GoTerm::getDescription).toArray());
        }
    }

    private void insert(String sql, Object[]... columns) {
        jdbcTemplate.execute(sql, (PreparedStatementCallback<Integer>) ps -> {
            for (int i = 0; i < columns.length; i++) {
                ps.setArray(i + 1, ps.getConnection().createArrayOf("text", columns[i]));
            }
            return ps.executeUpdate();
        });
    }

    private Map<String, Keyword> readKeywords(Set<String> names) {
        if (names.isEmpty()) {
            return Map.of();
        }
        return keywordRepository.findAllByNameIn(names).stream()
                .collect(Collectors.toMap(Keyword::getName, Function.identity()));
    }

    /**
     * Also updates the rows that were already stored with the incoming aspect and description.
     */
    private Map<String, GoTerm> readGoTerms(Map<String, GoTerm> incoming) {
        if (incoming.isEmpty()) {
            return Map.of();
        }
        var stored = new HashMap<String, GoTerm>();
        for (var term : goTermRepository.findAllByGoIdIn(incoming.keySet())) {
            stored.put(term.getGoId(), preferLast(term, incoming.get(term.getGoId())));
        }
        return stored;
    }

    private static GoTerm preferLast(GoTerm first, GoTerm last) {
        ProteinMergePolicy.mergeGoTermFields(first, last.getAspect(), last.getDescription());
        return first;
    }

    private record NewLinks(ProteinEntry entry, List<String> keywordNames, List<String> goIds) {
    }
}
