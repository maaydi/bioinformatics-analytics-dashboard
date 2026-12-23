package com.bioinformatics.importservice.resolver;

import com.bioinformatics.common.gene.entity.Keyword;
import com.bioinformatics.common.gene.repository.KeywordRepository;
import lombok.Locked;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Resolves and caches Keyword entities. Ensures uniqueness and persists any
 * new keywords encountered during UniProt import.
 *
 * <p>New rows are saved in their own transaction. If the chunk is rolled back, the
 * cached IDs still exist, so the following entries can use them.
 */
@Component
public class KeywordResolver {
    private final KeywordRepository keywordRepository;
    private final Map<String, Keyword> keywordCache = new ConcurrentHashMap<>();
    private final TransactionTemplate newTransaction;

    public KeywordResolver(KeywordRepository keywordRepository, PlatformTransactionManager transactionManager) {
        this.keywordRepository = keywordRepository;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Replaces the cache with the current database content.
     */
    @Locked.Write
    public void reload() {
        keywordCache.clear();
        keywordRepository.findAll()
                .forEach(keyword -> keywordCache.put(keyword.getName(), keyword));
    }

    @Locked.Write
    public List<Keyword> resolveKeywords(final List<Keyword> dataKeywords) {
        var names = dataKeywords.stream().map(Keyword::getName).collect(Collectors.toSet());
        var result = new ArrayList<Keyword>();
        var newKeys = new ArrayList<Keyword>();
        for (var name : names) {
            var k = keywordCache.get(name);
            if (Objects.nonNull(k)) {
                result.add(k);
            } else {
                newKeys.add(Keyword.builder().name(name).build());
            }
        }
        if (newKeys.isEmpty()) {
            return result;
        }
        var saved = newTransaction.execute(_ -> keywordRepository.saveAll(newKeys));
        saved.forEach(e -> keywordCache.put(e.getName(), e));
        result.addAll(saved);

        return result;
    }
}
