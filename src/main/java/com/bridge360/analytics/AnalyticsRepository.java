package com.bridge360.analytics;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AnalyticsRepository {
    private final Connection connection;

    public AnalyticsRepository(Connection connection) {
        this.connection = connection;
    }

    public Summary summarize(Long companyId) throws SQLException {
        var vacancies = new LinkedHashMap<String, Long>();
        List.of("open", "closed").forEach(status -> vacancies.put(status, 0L));
        var applications = new LinkedHashMap<String, Long>();
        List.of("proposed", "accepted", "rejected", "offer_confirmed", "started")
                .forEach(status -> applications.put(status, 0L));

        String sql = """
                WITH visible_vacancies AS (
                    SELECT id, status FROM vacancies
                    WHERE company_id = COALESCE(CAST(? AS BIGINT), company_id)
                )
                SELECT 'vacancy' AS kind, status, COUNT(*) AS total
                FROM visible_vacancies GROUP BY status
                UNION ALL
                SELECT 'application', a.status, COUNT(*)
                FROM applications a JOIN visible_vacancies v ON v.id = a.vacancy_id
                GROUP BY a.status
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, companyId, Types.BIGINT);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    var counts = "vacancy".equals(rows.getString("kind")) ? vacancies : applications;
                    counts.put(rows.getString("status"), rows.getLong("total"));
                }
            }
        }
        return new Summary(vacancies, applications);
    }

    public record Summary(Map<String, Long> vacancies, Map<String, Long> applications) {
    }
}
