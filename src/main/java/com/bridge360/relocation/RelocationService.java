package com.bridge360.relocation;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public class RelocationService {
    private final RelocationRepository relocationRepository;

    public RelocationService(Connection connection) {
        relocationRepository = new RelocationRepository(connection);
    }

    public List<RelocationItem> listForApplication(long applicationId) throws SQLException {
        return relocationRepository.listForApplication(applicationId);
    }

    public RelocationItem create(Actor actor, long applicationId, CreateRelocationRequest request) throws SQLException {
        actor.requireRole(Role.RECRUITER);
        return relocationRepository.insert(applicationId, request);
    }

}
