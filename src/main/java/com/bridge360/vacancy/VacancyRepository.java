package com.bridge360.vacancy;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;
import com.bridge360.common.ApiException;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

final class VacancyRepository {
    private final Connection connection;

    VacancyRepository(Connection connection) {
        this.connection = connection;
    }

    Vacancy insert(long companyId, CreateVacancyRequest input) throws SQLException {
        String sql = """
                INSERT INTO vacancies (company_id, title, specialization, min_experience_years, salary_max, description)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING *
                """;
        try (var query = connection.prepareStatement(sql)) {
            query.setLong(1, companyId);
            query.setString(2, input.title());
            query.setString(3, input.specialization());
            query.setInt(4, input.minExperienceYears());
            query.setBigDecimal(5, input.salaryBudgetMax());
            query.setString(6, input.description());
            try (var rows = query.executeQuery()) {
                rows.next();
                return read(rows);
            }
        }
    }

    List<Vacancy> list(Actor actor) throws SQLException {
        boolean ownOnly = actor.role() == Role.COMPANY;
        String sql = "SELECT * FROM vacancies" + (ownOnly ? " WHERE company_id = ?" : "") + " ORDER BY id DESC";
        try (var query = connection.prepareStatement(sql)) {
            if (ownOnly) query.setLong(1, actor.companyId());
            try (var rows = query.executeQuery()) {
                var vacancies = new ArrayList<Vacancy>();
                while (rows.next()) vacancies.add(read(rows));
                return vacancies;
            }
        }
    }

    Vacancy find(long id, boolean forUpdate) throws SQLException {
        String sql = "SELECT * FROM vacancies WHERE id = ?" + (forUpdate ? " FOR UPDATE" : "");
        try (var query = connection.prepareStatement(sql)) {
            query.setLong(1, id);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new ApiException(404, "Вакансия не найдена");
                return read(rows);
            }
        }
    }

    Vacancy close(long id) throws SQLException {
        String sql = """
                UPDATE vacancies SET status = 'closed', closed_at = clock_timestamp()
                WHERE id = ? AND status = 'open' RETURNING *
                """;
        try (var query = connection.prepareStatement(sql)) {
            query.setLong(1, id);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new ApiException(409, "Вакансия уже закрыта");
                return read(rows);
            }
        }
    }

    private static Vacancy read(ResultSet row) throws SQLException {
        var closed = row.getTimestamp("closed_at");
        return new Vacancy(row.getLong("id"), row.getLong("company_id"), row.getString("title"),
                row.getString("specialization"), row.getInt("min_experience_years"),
                row.getBigDecimal("salary_max"), row.getString("description"), row.getString("status"),
                row.getTimestamp("created_at").toInstant(), closed == null ? null : closed.toInstant());
    }
}
