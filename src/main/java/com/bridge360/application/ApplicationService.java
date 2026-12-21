package com.bridge360.application;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;
import com.bridge360.candidate.CandidateRepository;
import com.bridge360.relocation.RelocationRepository;
import com.bridge360.vacancy.VacancyService;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public final class ApplicationService {
    private final ApplicationRepository applications;
    private final CandidateRepository candidates;
    private final VacancyService vacancies;
    private final RelocationRepository relocation;

    public ApplicationService(Connection connection) {
        applications = new ApplicationRepository(connection);
        candidates = new CandidateRepository(connection);
        vacancies = new VacancyService(connection);
        relocation = new RelocationRepository(connection);
    }

    public boolean hasStarted(Actor actor, long vacancyId) throws SQLException {
        vacancies.get(actor, vacancyId);
        return applications.hasStarted(vacancyId);
    }

    public List<ApplicationView> listForVacancy(Actor actor, long vacancyId) throws SQLException {
        vacancies.get(actor, vacancyId);
        return applications.listForVacancy(vacancyId);
    }

    public List<ApplicationHistory> history(Actor actor, long applicationId) throws SQLException {
        var application = applications.find(applicationId);
        vacancies.get(actor, application.vacancyId());
        return applications.history(applicationId);
    }

    public ApplicationView create(Actor actor, long vacancyId, CreateApplicationRequest request) throws SQLException {
        actor.requireRole(Role.RECRUITER);
        vacancies.lockOpen(actor, vacancyId);
        var candidate = candidates.find(request.candidateId());
        var application = applications.insert(vacancyId, candidate);
        applications.addHistory(application.applicationId(), null, application.status(), actor, null);
        return application;
    }

    public ApplicationView changeStatus(Actor actor, long applicationId, ChangeStatusRequest request)
            throws SQLException {
        var transition = request.transition();
        actor.requireRole(transition.role);
        var application = applications.find(applicationId);
        vacancies.lockOpen(actor, application.vacancyId());
        applications.changeStatus(applicationId, transition);
        applications.addHistory(applicationId, transition.from, transition.status(), actor, request.reason());
        if (transition == ChangeStatusRequest.Transition.OFFER_CONFIRMED) {
            relocation.createChecklist(applicationId);
        }
        return new ApplicationView(applicationId, application.vacancyId(), transition.status(), application.candidate());
    }
}
