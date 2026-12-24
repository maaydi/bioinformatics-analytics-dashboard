package com.bioinformatics.importservice.batch;

import com.bioinformatics.common.providers.DataProvider;
import com.bioinformatics.importservice.dto.Constants;
import com.bioinformatics.importservice.dto.ImportStatus;
import com.bioinformatics.importservice.entity.ImportJob;
import com.bioinformatics.importservice.repository.ImportJobRepository;
import com.bioinformatics.importservice.service.JobRecoveryRunner;
import com.bioinformatics.importservice.service.MaterializedViewRefreshService;
import com.bioinformatics.importservice.writer.ProteinAggregateItemWriter;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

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
    @Autowired
    private ImportJobRepository importJobs;
    @Autowired
    private JobRecoveryRunner jobRecovery;
    @Autowired
    private PlatformTransactionManager transactionManager;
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
        // Hibernate generates this schema from the entities and maps the join table without the column that
        // gene-service's migration V1 creates for it.
        jdbc.execute("ALTER TABLE public.protein_go_term ADD COLUMN IF NOT EXISTS evidence_code VARCHAR(10)");
        jdbc.execute("TRUNCATE public.protein_entry, public.keyword, public.go_term CASCADE");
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
    void anEntryWithSeveralAcLinesIsStoredUnderItsFirstAccessionOnly() throws Exception {
        // The secondary accessions of the first entry include A10008, the primary accession of the second entry.
        var first = RECORD.replace("AC   %s;", "AC   %s; Q10008;\nAC   A10008; B10008;").formatted("P10008", "Kinase");
        var file = Files.writeString(uploads.resolve("several-ac.dat"), first + record("A10008", "Ligase"));

        assertThat(runImport(file)).isEqualTo(BatchStatus.COMPLETED);

        assertThat(jdbc.queryForList("SELECT accession FROM public.protein_entry", String.class))
                .containsExactlyInAnyOrder("P10008", "A10008");
    }

    @Test
    void keywordsAreStoredOnceWithoutEvidenceTags() throws Exception {
        var tagged = RECORD.replace("KW   %s.", """
                KW   ATP-binding {ECO:0000256|ARBA:ARBA00022840,
                KW   ECO:0000256|PROSITE-ProRule:PRU10141}; Kinase {ECO:0000256|ARBA:ARBA00022777};
                KW   Transferase.""".replace("                ", ""));
        var plain = RECORD.replace("KW   %s.", "KW   Kinase; Transferase.");
        var file = Files.writeString(uploads.resolve("tagged.dat"),
                tagged.formatted("P10009") + plain.formatted("P10010"));

        assertThat(runImport(file)).isEqualTo(BatchStatus.COMPLETED);

        assertThat(jdbc.queryForList("SELECT name FROM public.keyword ORDER BY name", String.class))
                .containsExactly("ATP-binding", "Kinase", "Transferase");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.protein_keyword", Integer.class)).isEqualTo(5);
    }

    @Test
    void goLinesAreStoredAsGoTermsWithTheirEvidenceCode() throws Exception {
        var first = RECORD.replace("KW   %s.", """
                KW   Kinase.
                DR   GO; GO:0005524; F:ATP binding; IEA:InterPro.
                DR   GO; GO:0004672; F:protein kinase activity; IDA:UniProtKB.
                DR   Pfam; PF00069; Pkinase; 1.""".replace("                ", ""));
        var second = RECORD.replace("KW   %s.", """
                KW   Kinase.
                DR   GO; GO:0005524; F:ATP binding; IDA:UniProtKB.""".replace("                ", ""));
        var file = Files.writeString(uploads.resolve("go.dat"), first.formatted("P10011") + second.formatted("P10012"));

        assertThat(runImport(file)).isEqualTo(BatchStatus.COMPLETED);

        assertThat(jdbc.queryForList("SELECT go_id || ' ' || aspect || ' ' || description FROM public.go_term ORDER BY go_id",
                String.class)).containsExactly("GO:0004672 F protein kinase activity", "GO:0005524 F ATP binding");
        assertThat(jdbc.queryForList("""
                SELECT p.accession || ' ' || g.go_id || ' ' || l.evidence_code
                FROM public.protein_go_term l
                JOIN public.protein_entry p ON p.id = l.protein_id
                JOIN public.go_term g ON g.id = l.go_term_id
                """, String.class)).containsExactlyInAnyOrder(
                "P10011 GO:0005524 IEA", "P10011 GO:0004672 IDA", "P10012 GO:0005524 IDA");
        assertThat(jdbc.queryForList("SELECT source FROM public.cross_reference", String.class)).containsExactly("Pfam");
    }

    @Test
    void everyFeatureIsStoredWithItsOwnNote() throws Exception {
        var content = RECORD.replace("KW   %s.", """
                KW   Kinase.
                FT   BINDING         1..2
                FT   MOD_RES         3
                FT                   /note="Phosphotyrosine; by
                FT                   autocatalysis"
                FT   VARIANT         P10020-2:4
                FT                   /note="A -> V"
                FT                   /id="VAR_1\"""".replace("                ", "")).formatted("P10020");
        var file = Files.writeString(uploads.resolve("features.dat"), content);

        assertThat(runImport(file)).isEqualTo(BatchStatus.COMPLETED);

        assertThat(jdbc.queryForList("""
                SELECT concat_ws('|', feature_type, start_pos, end_pos, note, feature_id)
                FROM public.protein_feature ORDER BY start_pos
                """, String.class))
                .containsExactly("BINDING|1|2", "MOD_RES|3|3|Phosphotyrosine; by autocatalysis", "VARIANT|4|4|A -> V|VAR_1");
    }

    @Test
    void importSkipsProteinsAddedByAnotherInstance() throws Exception {
        insertProtein(999999L, "P10003");

        assertThat(runImport(upload("P10003", "Kinase"))).isEqualTo(BatchStatus.COMPLETED);

        assertThat(jdbc.queryForList("SELECT entry_name FROM public.protein_entry", String.class))
                .containsExactly("OTHER_HUMAN");
    }

    @Test
    void anEntryRejectedByTheDatabaseIsSkippedAndTheOthersAreStored() throws Exception {
        var file = Files.writeString(uploads.resolve("mixed.dat"),
                record("P10004", "Kinase") + record("P10005", "Kinase") + record("P10006", "Kinase"));
        // Another instance commits P10005 after this job loaded its known accessions, so the database
        // rejects that entry with a unique-constraint violation.
        var rival = new AtomicBoolean(false);
        doAnswer(invocation -> {
            if (rival.compareAndSet(false, true)) {
                insertProtein(999998L, "P10005");
            }
            return invocation.callRealMethod();
        }).when(writer).write(any());

        var execution = jobOperator.start(unifiedUniProtImportJob, parametersFor(file));

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(storedLinks()).containsExactlyInAnyOrder("P10004 Kinase", "P10006 Kinase");
        var step = execution.getStepExecutions().iterator().next();
        assertThat(step.getWriteCount()).isEqualTo(2);
        assertThat(step.getWriteSkipCount()).isEqualTo(1);
    }

    @Test
    void theJobReportsHowManyEntriesWereSkippedAndWhy() throws Exception {
        insertProtein(999997L, "P10013");
        var malformed = RECORD.replace("KW   %s.", "KW   Kinase.\nDR   GO; F:ATP binding;").formatted("P10014");
        var file = Files.writeString(uploads.resolve("skipped.dat"),
                record("P10013", "Kinase") + malformed + record("P10015", "Kinase") + record("P10016", "Kinase"));
        var job = importJobs.save(ImportJob.builder()
                .status(ImportStatus.RUNNING).fileName("skipped.dat").totalEstimated(4).build());

        jobOperator.start(unifiedUniProtImportJob, parametersFor(file, job.getId()));

        var finished = importJobs.findById(job.getId()).orElseThrow();
        assertThat(finished.getStatus()).isEqualTo(ImportStatus.COMPLETED);
        assertThat(finished.getEntryCount()).isEqualTo(2);
        assertThat(finished.getSkippedExisting()).isEqualTo(1);
        assertThat(finished.getSkippedInvalid()).isEqualTo(1);
    }

    @Test
    void anUploadIsKeptForTheRestartAndDeletedOnceImported() throws Exception {
        var file = upload("P10017", "Kinase");
        var job = importJobs.save(ImportJob.builder()
                .status(ImportStatus.RUNNING).fileName("restart.dat").totalEstimated(1).build());
        doThrow(new IllegalStateException("database unavailable")).when(writer).write(any());
        jobOperator.start(unifiedUniProtImportJob, parametersFor(file, job.getId()));
        assertThat(statusOf(job)).isEqualTo(ImportStatus.FAILED);
        assertThat(file).exists();

        doCallRealMethod().when(writer).write(any());
        jobRecovery.run(new DefaultApplicationArguments());

        assertThat(statusOf(job)).isEqualTo(ImportStatus.COMPLETED);
        assertThat(storedLinks()).containsExactly("P10017 Kinase");
        assertThat(file).doesNotExist();
    }

    @Test
    void aRecoveredJobStaysCompletedAtTheNextStartup() throws Exception {
        var file = upload("P10018", "Kinase");
        var job = importJobs.save(ImportJob.builder()
                .status(ImportStatus.RUNNING).fileName("recovered.dat").totalEstimated(1).build());
        doThrow(new IllegalStateException("database unavailable")).when(writer).write(any());
        jobOperator.start(unifiedUniProtImportJob, parametersFor(file, job.getId()));
        doCallRealMethod().when(writer).write(any());
        jobRecovery.run(new DefaultApplicationArguments());
        assertThat(statusOf(job)).isEqualTo(ImportStatus.COMPLETED);

        jobRecovery.run(new DefaultApplicationArguments());

        assertThat(statusOf(job)).isEqualTo(ImportStatus.COMPLETED);
    }

    @Test
    void aFailedJobKeepsItsErrorWhenItsUploadIsGone() throws Exception {
        var file = upload("P10019", "Kinase");
        var job = importJobs.save(ImportJob.builder()
                .status(ImportStatus.RUNNING).fileName("gone.dat").totalEstimated(1).build());
        doThrow(new IllegalStateException("database unavailable")).when(writer).write(any());
        jobOperator.start(unifiedUniProtImportJob, parametersFor(file, job.getId()));
        var failed = importJobs.findById(job.getId()).orElseThrow();
        Files.delete(file);

        jobRecovery.run(new DefaultApplicationArguments());

        var afterStartup = importJobs.findById(job.getId()).orElseThrow();
        assertThat(afterStartup.getStatus()).isEqualTo(ImportStatus.FAILED);
        assertThat(afterStartup.getErrorMessage()).isEqualTo(failed.getErrorMessage());
        assertThat(afterStartup.getCompletedAt()).isEqualTo(failed.getCompletedAt());
    }

    private ImportStatus statusOf(ImportJob job) {
        return importJobs.findById(job.getId()).orElseThrow().getStatus();
    }

    private Path upload(String accession, String keyword) throws Exception {
        return Files.writeString(uploads.resolve(accession + ".dat"), record(accession, keyword));
    }

    private static String record(String accession, String keyword) {
        return RECORD.formatted(accession, keyword);
    }

    private BatchStatus runImport(Path file) throws Exception {
        return jobOperator.start(unifiedUniProtImportJob, parametersFor(file)).getStatus();
    }

    /** Commits in its own transaction, as another instance would, even when called from inside the step. */
    private void insertProtein(long id, String accession) {
        var otherInstance = new TransactionTemplate(transactionManager);
        otherInstance.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        otherInstance.executeWithoutResult(status -> jdbc.update("""
                INSERT INTO public.protein_entry
                    (id, accession, entry_name, reviewed, organism_name, taxid, length, evidence_level, created_at, updated_at)
                VALUES (?, ?, 'OTHER_HUMAN', true, 'Homo sapiens', 9606, 4, 1, now(), now())
                """, id, accession));
    }

    private static JobParameters parametersFor(Path file) {
        return parametersFor(file, UUID.randomUUID());
    }

    private static JobParameters parametersFor(Path file, UUID importJobId) {
        return new JobParametersBuilder()
                .addString(Constants.IMPORT_JOB_ID.getKey(), importJobId.toString())
                .addString(Constants.FILE_PATH.getKey(), file.toString())
                .addString(Constants.DATA_PROVIDER.getKey(), DataProvider.FILE.getKey())
                .toJobParameters();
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
