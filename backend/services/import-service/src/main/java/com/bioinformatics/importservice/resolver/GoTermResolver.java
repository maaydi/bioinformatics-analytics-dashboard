package com.bioinformatics.importservice.resolver;

import com.bioinformatics.common.gene.entity.GoTerm;
import com.bioinformatics.common.gene.repository.GoTermRepository;
import lombok.Locked;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves and caches GoTerm entities. Ensures uniqueness and persists any
 * new goTerm encountered during UniProt import.
 *
 * <p>New rows are saved in their own transaction. If the chunk is rolled back, the
 * cached IDs still exist, so the following entries can use them.
 */
@Component
public class GoTermResolver {
    private final GoTermRepository goTermRepository;
    private final Map<String, GoTerm> goTermCache = new ConcurrentHashMap<>();
    private final TransactionTemplate newTransaction;

    public GoTermResolver(GoTermRepository goTermRepository, PlatformTransactionManager transactionManager) {
        this.goTermRepository = goTermRepository;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Replaces the cache with the current database content.
     */
    @Locked.Write
    public void reload() {
        goTermCache.clear();
        goTermRepository.findAll()
                .forEach(goTerm -> goTermCache.put(goTerm.getGoId(), goTerm));
    }

    /**
     * Returns the persisted term for each GO id, saving the ones that are new. A GO id that is repeated in
     * the input is kept once, because {@code go_id} is unique.
     */
    @Locked.Write
    public Set<GoTerm> resolveGoTerms(final Set<GoTerm> goTermSet) {
        var result = new HashSet<GoTerm>();
        var newTerms = new HashMap<String, GoTerm>();
        for (var go : goTermSet) {
            var g = goTermCache.get(go.getGoId());
            if (Objects.nonNull(g)) {
                result.add(g);
            } else {
                newTerms.putIfAbsent(go.getGoId(), go);
            }
        }
        if (newTerms.isEmpty()) {
            return result;
        }
        var saved = newTransaction.execute(_ -> goTermRepository.saveAll(newTerms.values()));
        saved.forEach(e -> goTermCache.put(e.getGoId(), e));
        result.addAll(saved);

        return result;
    }
}
