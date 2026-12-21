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
        assertInvalidFields("{}", REQUIRED);
    }

    @Test
    void rejectsBlankTextNegativeExperienceAndZeroBudget() {
        assertInvalidFields("""
                {"title":" ", "specialization":"", "min_experience_years":-1, "salary_budget_max":0}
                """, REQUIRED);
    }

    @Test
    void rejectsOnlyNonBreakingSpacesInRequiredFields() {
        assertInvalidFields("""
                {"title":" \\u00a0 ", "specialization":"\\u202f\\u2007",
                 "min_experience_years":0, "salary_budget_max":100}
                """, Set.of("title", "specialization"));
    }

    @Test
    void rejectsUnpairedSurrogatesBeforeSaving() {
        assertInvalidFields("""
                {"title":"QA\\ud800", "specialization":"\\udc00Java", "description":"A\\ud800B",
                 "min_experience_years":0, "salary_budget_max":100}
                """, Set.of("title", "specialization", "description"));
    }

    @Test
    void trimsOnlyOuterSpacesAndPreservesUnicode() {
        var vacancy = parse("""
                {"title":"\\u00a0Инженер\\u00a0QA ", "specialization":" \\u202fJava\\u2007",
                 "description":"\\u00a0Тесты \\ud83d\\ude80\\u00a0",
                 "min_experience_years":0, "salary_budget_max":100}
                """);
        assertEquals("Инженер\u00a0QA", vacancy.title());
        assertEquals("Java", vacancy.specialization());
        assertEquals("Тесты 🚀", vacancy.description());
    }

    private static CreateVacancyRequest parse(String body) {
        var input = Json.parse(body.getBytes(StandardCharsets.UTF_8));
        return CreateVacancyRequest.parse(input);
    }

    private static void assertInvalidFields(String body, Set<String> expected) {
        var error = assertThrows(ApiException.class, () -> parse(body));
        assertEquals(400, error.status());
        assertEquals(expected, error.errors().keySet());
    }
}
