package com.bioinformatics.common.models;

import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the constraints of the shared import contract. The contract library itself has no validator. */
class ProteinEntryUpsertValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeFactory() {
        factory.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"P12345", "Q9Y6K9", "O00141", "A2BC19", "A0A024R161", "A0A0B4J2F0"})
    void acceptsUniProtAccessions(String accession) {
        assertThat(validator.validate(ProteinEntryUpsert.builder().accession(accession).build())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"P1234", "P123456", "p12345", "A0A024R16", "A0A024R1611", "P0A024R161", "P12345-2",
            "P12345 ", "TP53_HUMAN"})
    void refusesOtherValues(String accession) {
        assertThat(validator.validate(ProteinEntryUpsert.builder().accession(accession).build()))
                .extracting(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .containsExactly("accession: Invalid accession format");
    }
}
