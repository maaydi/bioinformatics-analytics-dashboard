package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.bioinformatics.shared.models.db.DbSchema.GENES_SCHEMA;

/**
 * Loads and saves {@link ProteinEntry#getGoEvidenceCodes()} for a merge. The code belongs to the link between a protein
 * and a GO term ({@code protein_go_term.evidence_code}), which the entity maps as a plain many-to-many.
 */
@Component
@RequiredArgsConstructor
public class GoEvidenceStore {

    private static final String SELECT_SQL = """
            SELECT l.protein_id, g.go_id, l.evidence_code
            FROM %1$s.protein_go_term l JOIN %1$s.go_term g ON g.id = l.go_term_id
            WHERE l.protein_id = ANY (?) AND l.evidence_code IS NOT NULL
            """.formatted(GENES_SCHEMA);

    private static final String UPDATE_SQL = """
            UPDATE %1$s.protein_go_term l
            SET evidence_code = t.evidence_code
            FROM unnest(?, ?, ?) AS t (protein_id, go_id, evidence_code)
            JOIN %1$s.go_term g ON g.go_id = t.go_id
            WHERE l.protein_id = t.protein_id AND l.go_term_id = g.id
              AND l.evidence_code IS DISTINCT FROM t.evidence_code
            """.formatted(GENES_SCHEMA);

    private final JdbcTemplate jdbcTemplate;

    /**
     * Fills the codes with stored entries, so that the merge can tell a new code from a stored one.
     */
    public void load(Collection<ProteinEntry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        var entriesById = entries.stream().collect(Collectors.toMap(ProteinEntry::getId, Function.identity()));
        jdbcTemplate.query(SELECT_SQL,
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("bigint", entriesById.keySet().toArray())),
                row -> {
                    entriesById.get(row.getLong(1)).getGoEvidenceCodes().put(row.getString(2), row.getString(3));
                });
    }

    /**
     * Writes the codes that differ from the stored ones. The entries and their GO term links must be flushed.
     */
    public void save(Collection<ProteinEntry> entries) {
        var proteinIds = new ArrayList<Long>();
        var goIds = new ArrayList<String>();
        var codes = new ArrayList<String>();
        for (var entry : entries) {
            entry.getGoEvidenceCodes().forEach((goId, code) -> {
                proteinIds.add(entry.getId());
                goIds.add(goId);
                codes.add(code);
            });
        }
        if (proteinIds.isEmpty()) {
            return;
        }
        jdbcTemplate.execute(UPDATE_SQL, (PreparedStatementCallback<Integer>) ps -> {
            var connection = ps.getConnection();
            ps.setArray(1, connection.createArrayOf("bigint", proteinIds.toArray()));
            ps.setArray(2, connection.createArrayOf("text", goIds.toArray()));
            ps.setArray(3, connection.createArrayOf("text", codes.toArray()));
            return ps.executeUpdate();
        });
    }
}
