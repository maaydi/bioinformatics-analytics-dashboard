package com.bioinformatics.geneservice.controller;

import com.bioinformatics.common.ratelimit.annotation.RateLimited;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.geneservice.interfaces.gene.GeneService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class InternalExportCountController {

    private final GeneService geneService;

    @PostMapping("/internal/v1/exports/gene-count")
    @RateLimited(key = "search")
    public long count(@RequestBody @Valid GeneSearchRequest request) {
        return geneService.count(request);
    }
}
