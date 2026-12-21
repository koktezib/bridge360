package com.bridge360.candidate;

import com.bridge360.common.ApiException;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

public final class CandidateRepository {
    private final Connection connection;

    public CandidateRepository(Connection connection) {
        this.connection = connection;
    }

    public Candidate find(long id, boolean forUpdate) throws SQLException {
        String sql = "SELECT * FROM candidates WHERE id = ?" + (forUpdate ? " FOR UPDATE" : "");
        try (var query = connection.prepareStatement(sql)) {
            query.setLong(1, id);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new ApiException(404, "Кандидат не найден");
                return read(rows);
            }
        }
    }

    public Optional<Candidate> findForCompany(long candidateId, long companyId) throws SQLException {
        String sql = """
                SELECT c.id AS candidate_id, c.full_name, c.specialization, c.experience_years, c.expected_salary
                FROM candidates c
                WHERE c.id = ? AND EXISTS (
                    SELECT 1
                    FROM applications a JOIN vacancies v ON v.id = a.vacancy_id
                    WHERE a.candidate_id = c.id AND v.company_id = ?
                )
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, candidateId);
            statement.setLong(2, companyId);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(readCandidate(rows)) : Optional.empty();
            }
        }
    }

    public static Candidate readCandidate(ResultSet row) throws SQLException {
        return new Candidate(row.getLong("candidate_id"), row.getString("full_name"),
                row.getString("specialization"), row.getInt("experience_years"),
                row.getBigDecimal("expected_salary"));
    }

    private static Candidate read(ResultSet row) throws SQLException {
        return new Candidate(row.getLong("id"), row.getString("full_name"), row.getString("specialization"),
                row.getInt("experience_years"),
                row.getBigDecimal("expected_salary"));
    }
}
