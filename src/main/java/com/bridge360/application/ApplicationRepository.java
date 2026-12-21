package com.bridge360.application;

import com.bridge360.access.Actor;
import com.bridge360.candidate.Candidate;
import com.bridge360.candidate.CandidateRepository;
import com.bridge360.common.ApiException;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ApplicationRepository {
    private static final String SELECT_APPLICATION = """
            SELECT a.id, a.vacancy_id, a.status, c.id AS candidate_id, c.full_name, c.specialization,
                   c.experience_years, c.expected_salary
            FROM applications a JOIN candidates c ON c.id = a.candidate_id
            """;
    private final Connection connection;

    public ApplicationRepository(Connection connection) {
        this.connection = connection;
    }

    public boolean exists(long applicationId) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT 1 FROM applications WHERE id = ?")) {
            statement.setLong(1, applicationId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    public boolean hasStarted(long vacancyId) throws SQLException {
        String sql = "SELECT 1 FROM applications WHERE vacancy_id = ? AND status = 'started' LIMIT 1";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, vacancyId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    public List<ApplicationView> listForVacancy(long vacancyId) throws SQLException {
        String sql = SELECT_APPLICATION + "WHERE a.vacancy_id = ? ORDER BY a.id";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, vacancyId);
            try (var rows = statement.executeQuery()) {
                var applications = new ArrayList<ApplicationView>();
                while (rows.next()) applications.add(read(rows));
                return applications;
            }
        }
    }

    ApplicationView find(long applicationId) throws SQLException {
        try (var statement = connection.prepareStatement(SELECT_APPLICATION + "WHERE a.id = ?")) {
            statement.setLong(1, applicationId);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) throw new ApiException(404, "Кандидатура не найдена");
                return read(rows);
            }
        }
    }

    private static ApplicationView read(ResultSet row) throws SQLException {
        return new ApplicationView(row.getLong("id"), row.getLong("vacancy_id"),
                row.getString("status"), CandidateRepository.readCandidate(row));
    }

    List<ApplicationHistory> history(long applicationId) throws SQLException {
        String sql = """
                SELECT id, previous_status, new_status, actor_role, actor_company_id, note, changed_at
                FROM application_history WHERE application_id = ? ORDER BY id
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, applicationId);
            try (var rows = statement.executeQuery()) {
                var events = new ArrayList<ApplicationHistory>();
                while (rows.next()) {
                    events.add(new ApplicationHistory(rows.getLong("id"), applicationId, rows.getString("previous_status"),
                            rows.getString("new_status"), rows.getString("actor_role"),
                            rows.getObject("actor_company_id", Long.class), rows.getString("note"),
                            rows.getTimestamp("changed_at").toInstant()));
                }
                return events;
            }
        }
    }

    ApplicationView insert(long vacancyId, Candidate candidate) throws SQLException {
        String sql = """
                INSERT INTO applications (vacancy_id, candidate_id) VALUES (?, ?)
                ON CONFLICT (vacancy_id, candidate_id) DO NOTHING
                RETURNING id, status
                """;
        try (var query = connection.prepareStatement(sql)) {
            query.setLong(1, vacancyId);
            query.setLong(2, candidate.candidateId());
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new ApiException(409, "Кандидат уже предложен на эту вакансию");
                return new ApplicationView(rows.getLong("id"), vacancyId, rows.getString("status"), candidate);
            }
        }
    }

    void changeStatus(long applicationId, ChangeStatusRequest.Transition transition) throws SQLException {
        String sql = "UPDATE applications SET status = ? WHERE id = ? AND status = ?";
        try (var query = connection.prepareStatement(sql)) {
            query.setString(1, transition.status());
            query.setLong(2, applicationId);
            query.setString(3, transition.from);
            if (query.executeUpdate() != 1) {
                throw new ApiException(409, "Недопустимый переход в статус " + transition.status());
            }
        }
    }

    void addHistory(long applicationId, String previous, String status, Actor actor, String reason)
            throws SQLException {
        String sql = """
                INSERT INTO application_history
                    (application_id, previous_status, new_status, actor_role, actor_company_id, note, changed_at)
                VALUES (?, ?, ?, ?, ?, ?, clock_timestamp())
                """;
        try (var query = connection.prepareStatement(sql)) {
            query.setLong(1, applicationId);
            query.setString(2, previous);
            query.setString(3, status);
            query.setString(4, actor.role().name().toLowerCase(Locale.ROOT));
            query.setObject(5, actor.companyId());
            query.setString(6, reason);
            query.executeUpdate();
        }
    }
}
