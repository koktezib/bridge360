package com.bridge360.company;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;
import com.bridge360.common.ApiException;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class CompanyRepository {
    private final Connection connection;

    public CompanyRepository(Connection connection) {
        this.connection = connection;
    }

    public void checkExists(Actor actor) throws SQLException {
        if (actor.role() == Role.RECRUITER) return;
        try (var query = connection.prepareStatement("SELECT 1 FROM companies WHERE id = ?")) {
            query.setLong(1, actor.companyId());
            try (var result = query.executeQuery()) {
                if (!result.next()) throw new ApiException(404, "Компания не найдена");
            }
        }
    }

    public List<Company> list(Actor actor) throws SQLException {
        boolean ownOnly = actor.role() == Role.COMPANY;
        String sql = "SELECT id, name FROM companies" + (ownOnly ? " WHERE id = ?" : "") + " ORDER BY id";
        try (var query = connection.prepareStatement(sql)) {
            if (ownOnly) query.setLong(1, actor.companyId());
            try (var rows = query.executeQuery()) {
                var companies = new ArrayList<Company>();
                while (rows.next()) companies.add(new Company(rows.getLong("id"), rows.getString("name")));
                return companies;
            }
        }
    }
}
