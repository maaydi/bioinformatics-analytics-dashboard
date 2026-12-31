package com.bioinformatics.geneservice.catalog.repository;

import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.DashboardKpis;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.EvidenceDistribution;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.KeywordFrequency;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.LengthHistogramBucket;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.LengthWeightCount;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.OrganismCount;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Aggregate queries over the catalog for the statistics API (ARCH-002 §3.3, task 4.10).
 *
 * <p>Each query applies the same {@link Specification} as the search, and returns aggregates only. The results follow
 * the legacy analytics views ({@code analytics.mv_*}) and filtered queries, so that the P6 parity check can compare
 * them. Ties are ordered by name, so that a limited list is the same on every call.
 *
 * <p>The caller runs all queries in one transaction, so that they read the same snapshot.
 */
@Repository
public class ProteinStatisticsRepository {

    /** {@code width_bucket(length, 0, 10000, 100)}: buckets of 100 residues; longer proteins fall in bucket 101. */
    static final int BUCKET_WIDTH = 100;
    private static final int BUCKET_UPPER_BOUND = 10_000;

    @PersistenceContext
    private EntityManager entityManager;

    public DashboardKpis kpis(Specification<ProteinEntry> spec) {
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var root = query.from(ProteinEntry.class);
        query.select(cb.tuple(
                cb.count(root),
                countWhere(cb, cb.isTrue(root.get("reviewed"))),
                countWhere(cb, cb.isFalse(root.get("reviewed"))),
                cb.countDistinct(root.get("organismName")),
                cb.countDistinct(root.get("taxid")),
                roundedAverage(cb, root.get("length")),
                roundedAverage(cb, root.get("molecularWeight")),
                cb.min(root.get("length")),
                cb.max(root.get("length"))));
        where(spec, root, query, cb);
        var row = entityManager.createQuery(query).getSingleResult();
        return new DashboardKpis(asLong(row.get(0)), asLong(row.get(1)), asLong(row.get(2)), asInt(row.get(3)),
                asInt(row.get(4)), asInt(row.get(5)), asLong(row.get(6)), asInt(row.get(7)), asInt(row.get(8)));
    }

    /**
     * Buckets of {@value #BUCKET_WIDTH} residues. {@code rangeMax} is inclusive, as in
     * {@code analytics.mv_length_histogram}.
     */
    public List<LengthHistogramBucket> lengthHistogram(Specification<ProteinEntry> spec) {
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var root = query.from(ProteinEntry.class);
        var bucket = cb.function("width_bucket", Integer.class, root.get("length"), cb.literal(0),
                cb.literal(BUCKET_UPPER_BOUND), cb.literal(BUCKET_UPPER_BOUND / BUCKET_WIDTH));
        query.select(cb.tuple(bucket, cb.count(root)));
        where(spec, root, query, cb);
        query.groupBy(bucket).orderBy(cb.asc(bucket));
        return entityManager.createQuery(query).getResultList().stream().map(row -> {
            var number = asInt(row.get(0));
            return new LengthHistogramBucket(number, (number - 1L) * BUCKET_WIDTH, number * (long) BUCKET_WIDTH - 1,
                    asLong(row.get(1)));
        }).toList();
    }

    /** The organisms with the most proteins, by name and taxon, as in {@code analytics.mv_organism_counts}. */
    public List<OrganismCount> organisms(Specification<ProteinEntry> spec, int limit) {
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var root = query.from(ProteinEntry.class);
        Expression<String> name = root.get("organismName");
        Expression<Integer> taxid = root.get("taxid");
        var total = cb.count(root);
        query.select(cb.tuple(name, taxid, total, countWhere(cb, cb.isTrue(root.get("reviewed"))),
                countWhere(cb, cb.isFalse(root.get("reviewed"))), roundedAverage(cb, root.get("length"))));
        where(spec, root, query, cb);
        query.groupBy(name, taxid).orderBy(cb.desc(total), cb.asc(name), cb.asc(taxid));
        return entityManager.createQuery(query).setMaxResults(limit).getResultList().stream()
                .map(row -> new OrganismCount(row.get(0, String.class), asInt(row.get(1)), asInt(row.get(2)),
                        asInt(row.get(3)), asInt(row.get(4)), asInt(row.get(5))))
                .toList();
    }

    /** Evidence levels 1 to 5 with the labels of {@code analytics.mv_evidence_distribution}. */
    public List<EvidenceDistribution> evidenceLevels(Specification<ProteinEntry> spec) {
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var root = query.from(ProteinEntry.class);
        Expression<Short> level = root.get("evidenceLevel");
        query.select(cb.tuple(level, cb.count(root)));
        where(spec, root, query, cb);
        query.groupBy(level).orderBy(cb.asc(level));
        return entityManager.createQuery(query).getResultList().stream().map(row -> {
            var number = asInt(row.get(0));
            return new EvidenceDistribution(number, evidenceLabel(number), asLong(row.get(1)));
        }).toList();
    }

    /** Proteins per keyword name, as in {@code analytics.mv_keyword_frequency}. */
    public List<KeywordFrequency> keywordFrequencies(Specification<ProteinEntry> spec, int limit) {
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var root = query.from(ProteinEntry.class);
        Expression<String> keyword = root.join("keywords").get("name");
        var count = cb.count(root);
        query.select(cb.tuple(keyword, count));
        where(spec, root, query, cb);
        query.groupBy(keyword).orderBy(cb.desc(count), cb.asc(keyword));
        return entityManager.createQuery(query).setMaxResults(limit).getResultList().stream()
                .map(row -> new KeywordFrequency(row.get(0, String.class), asLong(row.get(1))))
                .toList();
    }

    /**
     * Proteins per pair of length and molecular weight. A protein without a molecular weight has no place on this
     * chart and is left out; the legacy query failed on it.
     */
    public List<LengthWeightCount> lengthWeightCounts(Specification<ProteinEntry> spec) {
        var cb = entityManager.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var root = query.from(ProteinEntry.class);
        Expression<Integer> length = root.get("length");
        Expression<Integer> weight = root.get("molecularWeight");
        query.select(cb.tuple(length, weight, cb.count(root)));
        var filter = spec == null ? null : spec.toPredicate(root, query, cb);
        query.where(filter == null ? cb.isNotNull(weight) : cb.and(filter, cb.isNotNull(weight)));
        query.groupBy(length, weight).orderBy(cb.asc(length), cb.asc(weight));
        return entityManager.createQuery(query).getResultList().stream()
                .map(row -> new LengthWeightCount(asInt(row.get(0)), asInt(row.get(1)), asLong(row.get(2))))
                .toList();
    }

    static String evidenceLabel(int level) {
        return switch (level) {
            case 1 -> "Protein level";
            case 2 -> "Transcript level";
            case 3 -> "Homology";
            case 4 -> "Predicted";
            case 5 -> "Uncertain";
            default -> "Unknown";
        };
    }

    private static void where(Specification<ProteinEntry> spec, Root<ProteinEntry> root, CriteriaQuery<Tuple> query,
                              CriteriaBuilder cb) {
        var predicate = spec == null ? null : spec.toPredicate(root, query, cb);
        if (predicate != null) {
            query.where(predicate);
        }
    }

    private static Expression<Long> countWhere(CriteriaBuilder cb, Expression<Boolean> condition) {
        return cb.sum(cb.<Long>selectCase().when(condition, 1L).otherwise(0L));
    }

    /** {@code round(avg(x))}, half away from zero, as in the legacy views. */
    private static Expression<Long> roundedAverage(CriteriaBuilder cb, Expression<? extends Number> value) {
        return cb.function("round", Long.class, cb.avg(value));
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static int asInt(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
