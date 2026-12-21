package com.bridge360.application;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;
import com.bridge360.candidate.CandidateRepository;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public class ApplicationService {
    private final ApplicationRepository applicationRepository;
    private final CandidateRepository candidateRepository;

    public ApplicationService(Connection connection) {
        applicationRepository = new ApplicationRepository(connection);
        candidateRepository = new CandidateRepository(connection);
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
        candidateRepository.find(request.candidate_id(), false);
        return applicationRepository.insert(vacancy, request);
    }
}
