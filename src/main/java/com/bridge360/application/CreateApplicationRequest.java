package com.bridge360.application;

import com.bridge360.common.ApiException;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Set;

public record CreateApplicationRequest (Long candidate_id, String status, Instant createdAt) {

    private static final Set<String> FIELDS = Set.of(
            "candidate_id", "status", "created_at");

    private static final Set<String> STATUSES = Set.of(
            "proposed", "accepted", "rejected", "offer_confirmed", "started");

    public static CreateApplicationRequest parse(JsonNode body) {
        if (body == null || !body.isObject()) throw new ApiException(400, "Ожидается JSON-объект");
        var errors = new LinkedHashMap<String, String>();
        body.fieldNames().forEachRemaining(name -> {
            if (!FIELDS.contains(name)) errors.put(name, "Неизвестное поле");
        });

        Long candidateId = body.path("candidate_id").longValue();
        String status = body.path("status").textValue();
        Instant createdAt = Instant.now();

        if (candidateId == null || candidateId <= 0) errors.put("candidate_id", "Укажите идентификатор кандидата");
        if (!STATUSES.contains(status)) {
            errors.put("status", "Некорректный статус");
        }

        if (!errors.isEmpty()) throw new ApiException(400, "Проверьте поля запроса", errors);
        return new CreateApplicationRequest(candidateId, status, createdAt);
    }

    private static boolean validText(String value, int limit) {
        return value.indexOf(0) == -1 && value.codePointCount(0, value.length()) <= limit;
    }
}
