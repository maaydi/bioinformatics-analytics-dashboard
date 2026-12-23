package com.bioinformatics.importservice.resolver;

import com.bioinformatics.common.gene.service.ProteinEntryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Maintains an in-memory set of existing UniProt accessions and provides
 * a fast check to avoid inserting duplicate protein entries during import.
 *
 * <p>An accession is added when its entry is parsed, before it is written. The set is
 * therefore reloaded at the start of each job, so that a retry sees what was really saved.
 */
@Component
@RequiredArgsConstructor
public class ProteinAccessionResolver {
    private final ProteinEntryService proteinEntryService;
    private final Set<String> accessions = ConcurrentHashMap.newKeySet();

    /**
     * Replaces the known accessions with the current database content.
     */
    public void reload() {
        accessions.clear();
        accessions.addAll(proteinEntryService.findAllAccessions());
    }

    public boolean alreadyExists(String accession) {
        return !accessions.add(accession);
    }
}
