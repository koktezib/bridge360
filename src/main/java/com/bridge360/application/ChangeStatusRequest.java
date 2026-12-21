package com.bridge360.application;

import com.bridge360.access.Role;
import com.bridge360.common.ApiException;
import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public record ChangeStatusRequest(Transition transition, String reason) {
    private static final Pattern EDGE_SPACES = Pattern.compile("(?U)^\\s+|\\s+$");

    public enum Transition {
        ACCEPTED("proposed", Role.COMPANY),
        REJECTED("proposed", Role.COMPANY),
        OFFER_CONFIRMED("accepted", Role.COMPANY),
        STARTED("offer_confirmed", Role.RECRUITER);

        final String from;
        final Role role;

        Transition(String from, Role role) {
            this.from = from;
            this.role = role;
        }

        String status() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static ChangeStatusRequest parse(JsonNode body) {
        if (body == null || !body.isObject()) throw new ApiException(400, "Ожидается JSON-объект");
        body.fieldNames().forEachRemaining(name -> {
            if (!name.equals("status") && !name.equals("reason")) {
                throw new ApiException(400, "Неизвестное поле", Map.of(name, "Неизвестное поле"));
            }
        });
        var transition = parseTransition(body.path("status").textValue());
        String reason = body.path("reason").textValue();
        if (transition == Transition.REJECTED) {
            if (reason == null || reason.indexOf(0) >= 0 || reason.codePointCount(0, reason.length()) > 1000
                    || !StandardCharsets.UTF_8.newEncoder().canEncode(reason)) {
                throw new ApiException(400, "Укажите причину отказа длиной до 1000 символов");
            }
            reason = EDGE_SPACES.matcher(reason).replaceAll("");
            if (reason.isEmpty()) throw new ApiException(400, "Укажите причину отказа");
        } else if (body.has("reason")) {
            throw new ApiException(400, "Причину можно передать только при отказе");
        }
        return new ChangeStatusRequest(transition, reason);
    }

    private static Transition parseTransition(String status) {
        for (var transition : Transition.values()) {
            if (transition.status().equals(status)) return transition;
        }
        if ("proposed".equals(status)) throw new ApiException(409, "Нельзя вернуться в статус proposed");
        throw new ApiException(400, "Укажите допустимый статус кандидатуры");
    }
}
