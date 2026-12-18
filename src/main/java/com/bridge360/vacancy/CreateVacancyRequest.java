package com.bridge360.vacancy;

import com.bridge360.common.ApiException;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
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
        String title = body.path("title").textValue();
        String specialization = body.path("specialization").textValue();
        var experience = body.path("min_experience_years");
        var salary = body.path("salary_budget_max");
        String description = body.path("description").textValue();

        if (title == null || title.isBlank()) errors.put("title", "Укажите название вакансии");
        else if (!validText(title, 160)) errors.put("title", "Укажите текст до 160 символов");
        if (specialization == null || specialization.isBlank()) errors.put("specialization", "Укажите специализацию");
        else if (!validText(specialization, 120)) errors.put("specialization", "Укажите текст до 120 символов");
        if (!experience.isIntegralNumber() || !experience.canConvertToInt() || experience.intValue() < 0) {
            errors.put("min_experience_years", "Укажите целое число лет от нуля");
        }
        if (!salary.isNumber() || salary.decimalValue().signum() <= 0) {
            errors.put("salary_budget_max", "Бюджет должен быть больше нуля");
        } else if (salary.decimalValue().scale() > 16383
                || (long) salary.decimalValue().precision() - salary.decimalValue().scale() > 131072) {
            errors.put("salary_budget_max", "Сумма выходит за диапазон NUMERIC в PostgreSQL");
        }
        if (body.hasNonNull("description") && (description == null || !validText(description, 3000))) {
            errors.put("description", "Укажите текст до 3000 символов");
        }
        if (!errors.isEmpty()) throw new ApiException(400, "Проверьте поля запроса", errors);
        return new CreateVacancyRequest(title.strip(), specialization.strip(), experience.intValue(),
                salary.decimalValue(), description == null ? null : description.strip());
    }

    private static boolean validText(String value, int limit) {
        return value.indexOf(0) == -1 && value.codePointCount(0, value.length()) <= limit;
    }
}
