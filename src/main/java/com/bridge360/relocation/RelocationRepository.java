package com.bridge360.relocation;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class RelocationRepository {
    private final Connection connection;

    public RelocationRepository(Connection connection) {
        this.connection = connection;
    }

    public List<RelocationItem> listForApplication(long applicationId) throws SQLException {
        String sql = """
                SELECT id, item_order, title, completed FROM relocation_items
                WHERE application_id = ? ORDER BY item_order
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, applicationId);
            try (var rows = statement.executeQuery()) {
                var items = new ArrayList<RelocationItem>();
                while (rows.next()) {
                    items.add(new RelocationItem(rows.getLong("id"), rows.getInt("item_order"),
                            rows.getString("title"), rows.getBoolean("completed")));
                }
                return items;
            }
        }
    }
}
