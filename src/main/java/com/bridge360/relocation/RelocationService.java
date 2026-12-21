package com.bridge360.relocation;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;
import com.bridge360.application.ApplicationRepository;
import com.bridge360.common.ApiException;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public final class RelocationService {
    private final RelocationRepository items;
    private final ApplicationRepository applications;

    public RelocationService(Connection connection) {
        items = new RelocationRepository(connection);
        applications = new ApplicationRepository(connection);
    }

    public List<RelocationItem> listForApplication(Actor actor, long applicationId) throws SQLException {
        actor.requireRole(Role.RECRUITER);
        if (!applications.exists(applicationId)) throw new ApiException(404, "Кандидатура не найдена");
        return items.listForApplication(applicationId);
    }

    public RelocationItem markCompleted(Actor actor, long applicationId, long itemId) throws SQLException {
        actor.requireRole(Role.RECRUITER);
        var item = items.markCompleted(applicationId, itemId);
        if (item == null) throw new ApiException(404, "Пункт чек-листа не найден");
        return item;
    }
}
