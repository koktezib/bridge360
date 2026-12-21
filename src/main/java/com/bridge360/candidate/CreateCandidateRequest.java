package com.bridge360.candidate;

import com.bridge360.common.ApiException;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;

public record CreateCandidateRequest(String name, String specialization, int experienceYears,
                                     BigDecimal salaryExpectation) {
    public static CreateCandidateRequest parse(JsonNode body) {
        if (body == null || !body.isObject()) throw new ApiException(400, "Expected a JSON object");
        String name = requiredText(body, "name", 200);
        String specialization = requiredText(body, "specialization", 120);
        var experience = body.path("experience_years");
        if (!experience.isIntegralNumber() || !experience.canConvertToInt() || experience.intValue() < 0) {
            throw new ApiException(400, "experience_years must be a non-negative integer");
        }
        var salaryNode = body.path("salary_expectation");
        if (!salaryNode.isNumber()) throw new ApiException(400, "salary_expectation must be numeric");
        BigDecimal salary = salaryNode.decimalValue();
        if (salary.signum() <= 0 || salary.scale() > 16383
                || (long) salary.precision() - salary.scale() > 131072) {
            throw new ApiException(400, "salary_expectation must be positive and fit PostgreSQL NUMERIC");
        }
        return new CreateCandidateRequest(name, specialization, experience.intValue(), salary);
    }

    private static String requiredText(JsonNode body, String field, int limit) {
        String value = body.path(field).textValue();
        if (value == null || value.isBlank() || value.indexOf(0) >= 0
                || value.codePointCount(0, value.length()) > limit) {
            throw new ApiException(400, field + " must be non-blank text up to " + limit + " characters");
        }
        return value.strip();
    }
}
