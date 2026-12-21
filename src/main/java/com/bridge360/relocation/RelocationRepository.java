package com.bridge360.relocation;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class RelocationRepository {
    private final Connection connection;

    public RelocationRepository(Connection connection) {
        this.connection = connection;
    }

    public void createChecklist(long applicationId) throws SQLException {
        var titles = List.of(
                "Разрешение на работу",
                "Виза",
                "Жильё",
                "Первичное обустройство"
        );
        String sql = """
                INSERT INTO relocation_items (application_id, item_order, title, completed)
                VALUES (?, ?, ?, FALSE)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < titles.size(); i++) {
                statement.setLong(1, applicationId);
                statement.setInt(2, i + 1);
                statement.setString(3, titles.get(i));
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    public RelocationItem markCompleted(long applicationId, long itemId) throws SQLException {
        String sql = """
                UPDATE relocation_items SET completed = TRUE
                WHERE application_id = ? AND id = ?
                RETURNING id, item_order, title, completed
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, applicationId);
            statement.setLong(2, itemId);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? new RelocationItem(rows.getLong("id"), rows.getInt("item_order"),
                        rows.getString("title"), rows.getBoolean("completed")) : null;
            }
        }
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


    RelocationItem insert(long application_id, CreateRelocationRequest input) throws SQLException {
        String sql = """
                INSERT INTO relocation_items (application_id, item_order, title, completed)
                VALUES (?, ?, ?, ?) RETURNING *
                """;
        try (var query = connection.prepareStatement(sql)) {
            query.setLong(1, application_id);
            query.setLong(2, input.itemOrder());
            query.setString(3, input.title());
            query.setBoolean(4, input.competed());
            try (var rows = query.executeQuery()) {
                rows.next();
                return read(rows);
            }
        }
    }

    private static RelocationItem read(ResultSet row) throws SQLException {
        return new RelocationItem(
                row.getLong("id"),
                row.getInt("item_order"),
                row.getString("title"),
                row.getBoolean("completed"));
    }
}
