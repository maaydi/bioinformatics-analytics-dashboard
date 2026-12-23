package com.bioinformatics.importservice.listener;

import com.bioinformatics.importservice.resolver.GoTermResolver;
import com.bioinformatics.importservice.resolver.KeywordResolver;
import com.bioinformatics.importservice.resolver.ProteinAccessionResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.stereotype.Component;

/**
 * Reloads the in-memory lookups before each import job.
 *
 * <p>They can differ from the catalog after a failed write, or when another instance
 * has imported data.
 */
@Component
@RequiredArgsConstructor
public class ImportLookupReloadListener implements JobExecutionListener {

    private final ProteinAccessionResolver accessionResolver;
    private final KeywordResolver keywordResolver;
    private final GoTermResolver goTermResolver;

    @Override
    public void beforeJob(JobExecution jobExecution) {
        accessionResolver.reload();
        keywordResolver.reload();
        goTermResolver.reload();
    }
}
