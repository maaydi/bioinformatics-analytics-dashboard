package com.bioinformatics.importservice.uniprot.fileloader;

import com.bioinformatics.common.exception.MalformedFileException;
import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.importservice.config.ApplicationProperties;
import com.bioinformatics.importservice.dto.Constants;
import com.bioinformatics.importservice.listener.ImportProgressChunkListener;
import com.bioinformatics.importservice.listener.ImportUniprotSkipListener;
import com.bioinformatics.importservice.uniprot.ImportJobParameters;
import com.bioinformatics.importservice.uniprot.fileloader.processor.ProteinEntryItemProcessor;
import com.bioinformatics.importservice.uniprot.fileloader.reader.UniprotDatItemReader;
import com.bioinformatics.importservice.writer.ProteinAggregateItemWriter;
import lombok.RequiredArgsConstructor;
import org.hibernate.StaleObjectStateException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemStreamReader;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Spring Batch step that imports a UniProt {@code .dat} file: reads one record at a time, maps it to an entity, and
 * saves the new entries in chunks. Accessions that are already in the catalog are skipped.
 *
 * <p>How a job runs, including skipped and rejected entries: documentation/services/import-service.md.
 */
@Configuration
@Profile("!test")
@RequiredArgsConstructor
public class UniProtImportJobConfig {

    private final ApplicationProperties appProperties;

    /**
     * Reads the uploaded file. StepScope allows accessing jobParameters.
     */
    @Bean
    @StepScope
    UniprotDatItemReader uniprotDatReader(ImportJobParameters params) {
        return new UniprotDatItemReader(new FileSystemResource(params.getFilePath()));
    }

    @Bean
    Step uniProtImportStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            ItemStreamReader<String> uniprotDatReader,
            ProteinEntryItemProcessor processor,
            ProteinAggregateItemWriter writer,
            ImportProgressChunkListener progressChunkListener) {

        return new StepBuilder(Constants.IMPORT_STEP.getKey(), jobRepository)
                .<String, ProteinEntry>chunk(appProperties.batch().chunkSize())
                .listener(progressChunkListener)
                .transactionManager(transactionManager)
                .reader(uniprotDatReader)
                .processor(processor)
                .writer(writer)
                .faultTolerant() // Allows configuring skip policies
                .skip(MalformedFileException.class) // skip malformed uniprot
                .skip(ConstraintViolationException.class) // skip SQL constraint violation
                .skip(StaleObjectStateException.class) // skip concurrency access
                .skipLimit(appProperties.batch().skipLimit())
                .listener(new ImportUniprotSkipListener())
                .build();
    }

}
