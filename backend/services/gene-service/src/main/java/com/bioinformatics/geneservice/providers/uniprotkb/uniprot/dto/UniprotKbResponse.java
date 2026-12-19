package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;


import java.util.List;

public record UniprotKbResponse<T>(List<T> results) {
}
