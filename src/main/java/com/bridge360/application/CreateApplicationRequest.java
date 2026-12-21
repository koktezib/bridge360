package com.bridge360.application;

import com.bridge360.common.ApiException;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;

public record CreateApplicationRequest(long candidateId) {

    public static CreateApplicationRequest parse(JsonNode body) {
        if (body == null || !body.isObject()) throw new ApiException(400, "Ожидается JSON-объект");
        var errors = new LinkedHashMap<String, String>();
        body.fieldNames().forEachRemaining(name -> {
            if (!name.equals("candidate_id") && !name.equals("status")) errors.put(name, "Неизвестное поле");
        });

        var id = body.path("candidate_id");
        if (!id.isIntegralNumber() || !id.canConvertToLong() || id.longValue() <= 0) {
            errors.put("candidate_id", "Укажите целый положительный идентификатор кандидата");
        }
        if (body.has("status") && !"proposed".equals(body.get("status").textValue())) {
            errors.put("status", "Новая кандидатура может иметь только статус proposed");
        }

        if (!errors.isEmpty()) throw new ApiException(400, "Проверьте поля запроса", errors);
        return new CreateApplicationRequest(id.longValue());
    }
}
