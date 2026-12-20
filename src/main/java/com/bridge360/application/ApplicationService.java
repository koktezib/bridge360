package com.bridge360.application;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public class ApplicationService {
    private final ApplicationRepository applicationRepository;

    public ApplicationService(Connection connection) {
        applicationRepository = new ApplicationRepository(connection);
    }

    public boolean hasStarted(long vacancyId)  throws SQLException{
        return applicationRepository.hasStarted(vacancyId);
    }

    public List<ApplicationView> listForVacancy(long vacancyId) throws SQLException {
        return applicationRepository.listForVacancy(vacancyId);
    }

    public List<ApplicationHistory> history(long applicationId) throws SQLException {
        return applicationRepository.history(applicationId);
    }

    public ApplicationView create(Actor actor, Long vacancy, CreateApplicationRequest request) throws SQLException {
        actor.requireRole(Role.RECRUITER);
        return applicationRepository.insert(vacancy, request);
    }
}
