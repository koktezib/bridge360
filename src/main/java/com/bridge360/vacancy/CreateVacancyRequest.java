package com.bridge360.vacancy;

import com.bridge360.common.ApiException;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public record CreateVacancyRequest(String title, String specialization, int minExperienceYears,
                                   BigDecimal salaryBudgetMax, String description) {
    private static final Set<String> FIELDS = Set.of(
            "title", "specialization", "min_experience_years", "salary_budget_max", "description");

    public static CreateVacancyRequest parse(JsonNode body) {
        if (body == null || !body.isObject()) throw new ApiException(400, "Ожидается JSON-объект");
        var errors = new LinkedHashMap<String, String>();
        body.fieldNames().forEachRemaining(name -> {
            if (!FIELDS.contains(name)) errors.put(name, "Неизвестное поле");
        });
        String title = readText(body, "title", 160, errors);
        String specialization = readText(body, "specialization", 120, errors);
        String description = readText(body, "description", 3000, errors);
        var experience = body.path("min_experience_years");
        var salary = body.path("salary_budget_max");

        if (title == null || title.isEmpty()) errors.putIfAbsent("title", "Укажите название вакансии");
        if (specialization == null || specialization.isEmpty()) {
            errors.putIfAbsent("specialization", "Укажите специализацию");
        }
        if (!experience.isIntegralNumber() || !experience.canConvertToInt() || experience.intValue() < 0) {
            errors.put("min_experience_years", "Укажите целое число лет от нуля");
        }
        if (!salary.isNumber() || salary.decimalValue().signum() <= 0) {
            errors.put("salary_budget_max", "Бюджет должен быть больше нуля");
        } else if (salary.decimalValue().scale() > 16383
                || (long) salary.decimalValue().precision() - salary.decimalValue().scale() > 131072) {
            errors.put("salary_budget_max", "Сумма выходит за диапазон NUMERIC в PostgreSQL");
        }
        if (!errors.isEmpty()) throw new ApiException(400, "Проверьте поля запроса", errors);
        return new CreateVacancyRequest(title, specialization, experience.intValue(), salary.decimalValue(), description);
    }

    private static String readText(JsonNode body, String field, int limit, Map<String, String> errors) {
        if (!body.hasNonNull(field)) return null;
        String value = body.get(field).textValue();
        if (value == null || value.codePointCount(0, value.length()) > limit) {
            errors.put(field, "Укажите текст до " + limit + " символов");
            return null;
        }
        if (value.indexOf(0) >= 0 || !StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            errors.put(field, "Текст содержит недопустимые символы");
            return null;
        }
        int start = 0;
        int end = value.length();
        while (start < end && isSpace(value.charAt(start))) start++;
        while (end > start && isSpace(value.charAt(end - 1))) end--;
        return value.substring(start, end);
    }

    private static boolean isSpace(char ch) {
        return Character.isWhitespace(ch) || Character.isSpaceChar(ch);
    }
}
