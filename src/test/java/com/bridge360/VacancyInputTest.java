package com.bridge360;

import com.bridge360.common.ApiException;
import com.bridge360.common.Json;
import com.bridge360.vacancy.CreateVacancyRequest;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VacancyInputTest {
    private static final Set<String> REQUIRED = Set.of(
            "title", "specialization", "min_experience_years", "salary_budget_max");

    @Test
    void reportsMissingFields() {
        assertInvalidFields("{}");
    }

    @Test
    void rejectsBlankTextNegativeExperienceAndZeroBudget() {
        assertInvalidFields("""
                {"title":" ", "specialization":"", "min_experience_years":-1, "salary_budget_max":0}
                """);
    }

    private static void assertInvalidFields(String body) {
        var input = Json.parse(body.getBytes(StandardCharsets.UTF_8));
        var error = assertThrows(ApiException.class, () -> CreateVacancyRequest.parse(input));
        assertEquals(400, error.status());
        assertEquals(REQUIRED, error.errors().keySet());
    }
}
