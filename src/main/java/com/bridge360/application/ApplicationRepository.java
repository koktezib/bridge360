package com.bridge360.application;

import com.bridge360.candidate.CandidateRepository;
import com.bridge360.relocation.CreateRelocationRequest;
import com.bridge360.relocation.RelocationItem;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

public final class ApplicationRepository {
    private final Connection connection;

    public ApplicationRepository(Connection connection) {
        this.connection = connection;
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
        String sql = """
                SELECT a.id, a.status, c.id AS candidate_id, c.full_name, c.specialization,
                       c.experience_years, c.expected_salary
                FROM applications a JOIN candidates c ON c.id = a.candidate_id
                WHERE a.vacancy_id = ?
                ORDER BY a.id
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, vacancyId);
            try (var rows = statement.executeQuery()) {
                var applications = new ArrayList<ApplicationView>();
                while (rows.next()) {
                    applications.add(
                            new ApplicationView(
                                    rows.getLong("id"),
                                    rows.getString("status"),
                                    CandidateRepository.readCandidate(rows)));
                }
                return applications;
            }
        }
    }

    public List<ApplicationHistory> history(long applicationId) throws SQLException {
        String sql = """
                SELECT id, previous_status, new_status, actor_role, actor_company_id, note, changed_at
                FROM application_history WHERE application_id = ? ORDER BY id
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, applicationId);
            try (var rows = statement.executeQuery()) {
                var events = new ArrayList<ApplicationHistory>();
                while (rows.next()) {
                    events.add(
                            new ApplicationHistory(
                                    rows.getLong("id"),
                                    rows.getString("previous_status"),
                                    rows.getString("new_status"),
                                    rows.getString("actor_role"),
                                    rows.getObject("actor_company_id",
                                            Long.class),
                                    rows.getString("note"),
                                    rows.getTimestamp("changed_at").toInstant()));
                }
                return events;
            }
        }
    }

    ApplicationView insert(long vacancyId, CreateApplicationRequest input) throws SQLException {
        String sql = """
                INSERT INTO applications (vacancy_id, candidate_id, status, created_at)
                VALUES (?, ?, ?, ?) RETURNING *
                """;
        try (var query = connection.prepareStatement(sql)) {
            query.setLong(1, vacancyId);
            query.setLong(2, input.candidate_id());
            query.setString(3, input.status());
            query.setTimestamp(4, Timestamp.from(input.createdAt()));
            try (var rows = query.executeQuery()) {
                rows.next();
                return new ApplicationView(
                        rows.getLong("id"),
                        rows.getString("status"), null);
            }
        }
    }
}
