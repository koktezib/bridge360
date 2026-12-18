package com.bridge360.access;

import com.bridge360.common.ApiException;
import com.sun.net.httpserver.Headers;

import java.util.Locale;

public record Actor(Role role, Long companyId) {

    public static Actor from(Headers headers) {
        String role = single(headers, "X-Role").toLowerCase(Locale.ROOT);
        return switch (role) {
            case "recruiter" -> new Actor(Role.RECRUITER, null);
            case "company" -> new Actor(Role.COMPANY, positiveId(single(headers, "X-Company-Id"), "X-Company-Id"));
            default -> throw new ApiException(400, "В X-Role укажите company или recruiter");
        };
    }

    private static String single(Headers headers, String name) {
        var values = headers.get(name);
        if (values == null || values.size() != 1 || values.get(0).isBlank()) {
            throw new ApiException(400, "Укажите одно значение заголовка " + name);
        }
        return values.get(0).strip();
    }

    public static long positiveId(String value, String name) {
        long id;
        try {
            id = Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new ApiException(400, name + " должен быть целым числом");
        }
        if (id <= 0) throw new ApiException(400, name + " должен быть больше нуля");
        return id;
    }

    public void requireRole(Role required) {
        if (role != required) throw new ApiException(403, "У этой роли нет прав на операцию");
    }

    public void checkCompany(long ownerId) {
        if (role == Role.COMPANY && companyId != ownerId) {
            throw new ApiException(403, "Вакансия принадлежит другой компании");
        }
    }
}
