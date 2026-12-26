package com.uobkh.caseapi.configuration;

import com.uobkh.caseapi.casehandling.CasePayloadFields;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigurationValidationTest {
    @Test
    void acceptsOneToFiveCharacterPrefixesAndRejectsLongValues() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (String prefix : List.of("A", "CA", "ABC", "AB12", "ACCT1")) {
                var request = new ConfigurationDtos.CreateRequestTypeRequest("TYPE_1", "Type", null,
                        "published-main", prefix, LocalDate.of(2026, 1, 1), null, null, null);
                assertThat(validator.validate(request)).isEmpty();
            }
            var invalid = new ConfigurationDtos.CreateRequestTypeRequest("TYPE_1", "Type", null,
                    "published-main", "ACCOUNT", LocalDate.of(2026, 1, 1), null, null, null);
            assertThat(validator.validate(invalid)).anyMatch(violation ->
                    violation.getPropertyPath().toString().equals("prefix"));
        }
    }

    @Test
    void validatesPayloadFieldCountAndReservedWorkflowVariables() {
        assertThat(CasePayloadFields.errors(List.of("approved")))
                .contains("Case data field names cannot be platform-owned");
        assertThat(CasePayloadFields.errors(IntStream.range(0, 100).mapToObj(i -> "field_" + i).toList()))
                .isEmpty();
        assertThat(CasePayloadFields.errors(IntStream.range(0, 101).mapToObj(i -> "field_" + i).toList()))
                .contains("At most 100 case data fields are allowed");
    }
}
