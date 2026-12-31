package com.bioinformatics.geneservice.catalog.web;

import com.bioinformatics.common.config.security.ServiceTokenAuthenticationToken;
import com.bioinformatics.common.exception.PayloadTooLargeException;
import com.bioinformatics.gene.model.v1.IngestionChunkResult;
import com.bioinformatics.gene.model.v1.IngestionCompletion;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.geneservice.catalog.service.ProteinIngestionCompletionService;
import com.bioinformatics.geneservice.catalog.service.ProteinIngestionService;
import com.bioinformatics.geneservice.config.InternalApiProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Internal write API of the catalog (ARCH-002 §3.3). The {@code /internal/**} security chain requires a service token
 * with the {@code catalog:write} scope.
 *
 * <p>It has no rate limit, because one import sends many chunks from the same address.
 */
@RestController
@RequestMapping("/internal/v1/protein-ingestions")
@RequiredArgsConstructor
public class InternalProteinIngestionController {

    private final ProteinIngestionService ingestionService;
    private final ProteinIngestionCompletionService completionService;
    private final InternalApiProperties limits;

    /**
     * Merges one chunk. The first chunk registers the ingestion.
     *
     * <p>The entries have no {@code @Valid}, because one invalid entry must not refuse the whole chunk. The service
     * checks each entry and returns the invalid ones as rejected items.
     */
    @PostMapping("/{ingestionId}/entries")
    public IngestionChunkResult upsertChunk(
            @PathVariable @NotBlank @Size(max = 100) String ingestionId,
            @RequestParam @Pattern(regexp = "FILE_DAT|FILE_TSV|UNIPROT_API",
                    message = "must be FILE_DAT, FILE_TSV, or UNIPROT_API") String sourceType,
            @RequestBody @NotEmpty(message = "must not be empty") List<ProteinEntryUpsert> entries,
            ServiceTokenAuthenticationToken caller) {
        if (entries.size() > limits.maxChunkSize()) {
            throw new PayloadTooLargeException("Chunk has " + entries.size() + " entries, the maximum is "
                    + limits.maxChunkSize());
        }
        return ingestionService.upsertChunk(ingestionId, sourceType, actorOf(caller), entries);
    }

    /**
     * Ends the ingestion. The caller can repeat the call after an error or a timeout.
     */
    @PostMapping("/{ingestionId}/completion")
    public IngestionCompletion completeIngestion(@PathVariable @NotBlank @Size(max = 100) String ingestionId,
                                                 ServiceTokenAuthenticationToken caller) {
        return completionService.complete(ingestionId, actorOf(caller));
    }

    private static CatalogActor actorOf(ServiceTokenAuthenticationToken caller) {
        var service = caller.getPrincipal();
        var user = caller.getActorSub();
        return user == null
                ? new CatalogActor(service, ProteinIngestionService.ACTOR_TYPE_SERVICE, service)
                : new CatalogActor(user, ProteinIngestionService.ACTOR_TYPE_USER, service);
    }
}
