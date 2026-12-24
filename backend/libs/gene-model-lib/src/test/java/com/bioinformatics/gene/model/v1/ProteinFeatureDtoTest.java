package com.bioinformatics.gene.model.v1;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProteinFeatureDtoTest {

    @Test
    void exportsAnUnknownPositionAsAQuestionMark() {
        assertEquals("(1,?)", position(ProteinFeatureDto.builder().featureType("CHAIN").startPos(1).build()));
        assertEquals("(1,20)", position(ProteinFeatureDto.builder().featureType("CHAIN").startPos(1).endPos(20).build()));
    }

    private static Object position(ProteinFeatureDto feature) {
        return feature.row().get("Position");
    }
}
