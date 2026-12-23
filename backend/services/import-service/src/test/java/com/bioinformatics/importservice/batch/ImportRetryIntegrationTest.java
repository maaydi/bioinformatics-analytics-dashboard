package com.bioinformatics.importservice.batch;

import com.bioinformatics.common.providers.DataProvider;
import com.bioinformatics.importservice.dto.Constants;
import com.bioinformatics.importservice.service.MaterializedViewRefreshService;
import com.bioinformatics.importservice.writer.ProteinAggregateItemWriter;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

/**
 * Runs the real import job against PostgreSQL to check what is left behind by a failed write.
 */
@SpringBootTest
class ImportRetryIntegrationTest {

    private static final String RECORD = """
            ID   TEST_HUMAN              Reviewed;         4 AA.
            AC   %s;
            OS   Homo sapiens (Human).
            OX   NCBI_TaxID=9606;
            PE   1: Evidence at protein level;
            KW   %s.
            SQ   SEQUENCE   4 AA;  500 MW;  ABCDEF0123456789 CRC64;
                 MKTA
            //
            """;

    @Autowired
    private JobOperator jobOperator;
    @Autowired
    private Job unifiedUniProtImportJob;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoSpyBean
    private ProteinAggregateItemWriter writer;
    @MockitoBean
    private MaterializedViewRefreshService refreshService;
    @MockitoBean
    private CacheManager cacheManager;
    @TempDir
    private Path uploads;

    @BeforeEach
    void emptyCatalog() {
        jdbc.execute("TRUNCATE public.protein_entry, public.keyword CASCADE");
    }

    @Test
    void retryAfterAFailedWriteImportsTheMissingProtein() throws Exception {
        var file = upload("P10001", "Kinase");
        doThrow(new IllegalStateException("database unavailable")).when(writer).write(any());
        assertThat(runImport(file)).isEqualTo(BatchStatus.FAILED);
        assertThat(storedLinks()).isEmpty();

        doCallRealMethod().when(writer).write(any());

        assertThat(runImport(file)).isEqualTo(BatchStatus.COMPLETED);
        assertThat(storedLinks()).containsExactly("P10001 Kinase");
    }

    @Test
    void itemsRewrittenAfterARollbackKeepTheirNewKeywords() throws Exception {
        var file = upload("P10002", "Ligase");
        doThrow(new ConstraintViolationException("rejected chunk", new SQLException(), "any"))
                .doCallRealMethod()
                .when(writer).write(any());

        assertThat(runImport(file)).isEqualTo(BatchStatus.COMPLETED);
        assertThat(storedLinks()).containsExactly("P10002 Ligase");
    }

    @Test
    void importSkipsProteinsAddedByAnotherInstance() throws Exception {
        jdbc.update("""
                INSERT INTO public.protein_entry
                    (id, accession, entry_name, reviewed, organism_name, taxid, length, evidence_level, created_at, updated_at)
                VALUES (999999, 'P10003', 'OTHER_HUMAN', true, 'Homo sapiens', 9606, 4, 1, now(), now())
                """);

        assertThat(runImport(upload("P10003", "Kinase"))).isEqualTo(BatchStatus.COMPLETED);

        assertThat(jdbc.queryForList("SELECT entry_name FROM public.protein_entry", String.class))
                .containsExactly("OTHER_HUMAN");
    }

    private Path upload(String accession, String keyword) throws Exception {
        return Files.writeString(uploads.resolve(accession + ".dat"), RECORD.formatted(accession, keyword));
    }

    private BatchStatus runImport(Path file) throws Exception {
        var parameters = new JobParametersBuilder()
                .addString(Constants.IMPORT_JOB_ID.getKey(), UUID.randomUUID().toString())
                .addString(Constants.FILE_PATH.getKey(), file.toString())
                .addString(Constants.DATA_PROVIDER.getKey(), DataProvider.FILE.getKey())
                .toJobParameters();
        return jobOperator.start(unifiedUniProtImportJob, parameters).getStatus();
    }

    private List<String> storedLinks() {
        return jdbc.queryForList("""
                SELECT p.accession || ' ' || k.name
                FROM public.protein_entry p
                JOIN public.protein_keyword pk ON pk.protein_id = p.id
                JOIN public.keyword k ON k.id = pk.keyword_id
                """, String.class);
    }
}
