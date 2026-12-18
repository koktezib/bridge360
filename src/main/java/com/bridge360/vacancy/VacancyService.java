package com.bridge360.vacancy;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;
import com.bridge360.application.ApplicationRepository;
import com.bridge360.common.ApiException;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public final class VacancyService {
    private final VacancyRepository vacancies;
    private final ApplicationRepository applications;

    public VacancyService(Connection connection) {
        vacancies = new VacancyRepository(connection);
        applications = new ApplicationRepository(connection);
    }

    public Vacancy create(Actor actor, CreateVacancyRequest request) throws SQLException {
        actor.requireRole(Role.COMPANY);
        return vacancies.insert(actor.companyId(), request);
    }

    public List<Vacancy> list(Actor actor) throws SQLException {
        return vacancies.list(actor);
    }

    public Vacancy get(Actor actor, long id) throws SQLException {
        var vacancy = vacancies.find(id, false);
        actor.checkCompany(vacancy.companyId());
        return vacancy;
    }

    public VacancyDetails details(Actor actor, long id) throws SQLException {
        var vacancy = get(actor, id);
        return new VacancyDetails(vacancy, applications.listForVacancy(id));
    }

    public Vacancy lockOpen(Actor actor, long id) throws SQLException {
        var vacancy = vacancies.find(id, true);
        actor.checkCompany(vacancy.companyId());
        if (!"open".equals(vacancy.status())) throw new ApiException(409, "Вакансия уже закрыта");
        return vacancy;
    }

    public Vacancy close(Actor actor, long id) throws SQLException {
        actor.requireRole(Role.RECRUITER);
        lockOpen(actor, id);
        if (!applications.hasStarted(id)) {
            throw new ApiException(409, "По вакансии ещё никто не вышел на работу");
        }
        return vacancies.close(id);
    }
}
