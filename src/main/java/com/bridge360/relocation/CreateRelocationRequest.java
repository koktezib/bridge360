package com.bridge360.relocation;

import com.bridge360.common.ApiException;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Set;

public record CreateRelocationRequest (Long itemOrder, String title, Boolean competed) {

    private static final Set<String> FIELDS = Set.of(
            "application_id", "item_order", "title", "completed");

    public static CreateRelocationRequest parse(JsonNode body) {
        if (body == null || !body.isObject()) throw new ApiException(400, "Ожидается JSON-объект");
        var errors = new LinkedHashMap<String, String>();
        body.fieldNames().forEachRemaining(name -> {
            if (!FIELDS.contains(name)) errors.put(name, "Неизвестное поле");
        });

        Long itemOrder = body.path("item_order").longValue();
        String title = body.path("title").textValue();
        Boolean competed = body.path("completed").booleanValue();

        if (itemOrder == null || itemOrder <= 0) errors.put("item_order", "Укажите номер шага релокации");
        if (title == null || title.isBlank()) errors.put("title", "Укажите название этапа релокации");
        else if (!validText(title, 160)) errors.put("title", "Укажите текст до 160 символов");
        if (competed == null) errors.put("competed", "Укажите, завершающий ли это шаг");

        if (!errors.isEmpty()) throw new ApiException(400, "Проверьте поля запроса", errors);
        return new CreateRelocationRequest(itemOrder, title, competed);
    }

    private static boolean validText(String value, int limit) {
        return value.indexOf(0) == -1 && value.codePointCount(0, value.length()) <= limit;
    }
}
