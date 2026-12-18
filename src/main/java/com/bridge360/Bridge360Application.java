package com.bridge360;

import com.bridge360.common.Json;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.Executors;

public final class Bridge360Application {
    private static final String SWAGGER = "/META-INF/resources/webjars/swagger-ui/5.32.2/";

    public static void main(String[] args) throws IOException {
        var env = System.getenv();
        var db = new Database(env.getOrDefault("DB_URL", "jdbc:postgresql://localhost:5436/bridge360"),
                env.getOrDefault("DB_USER", "bridge360"), env.getOrDefault("DB_PASSWORD", "bridge360_local"));
        db.migrate();
        var server = start(db, Integer.parseInt(env.getOrDefault("API_PORT", "8086")));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(1)));
        System.out.println("Bridge360  http://localhost:" + server.getAddress().getPort() + "/swagger-ui/index.html");
    }

    public static HttpServer start(Database db, int port) throws IOException {
        String host = System.getenv().getOrDefault("API_HOST", "127.0.0.1");
        var server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.createContext("/api/", new ApiHandler(db));
        server.createContext("/", exchange -> {
            try (exchange) {
                switch (exchange.getRequestURI().getPath()) {
                    case "/health", "/actuator/health" -> health(exchange, db);
                    case "/openapi.yaml" -> resource(exchange, "/openapi.yaml", "application/yaml");
                    case "/", "/swagger-ui/", "/swagger-ui/index.html" ->
                            resource(exchange, "/swagger.html", "text/html; charset=utf-8");
                    case "/swagger-ui/swagger-ui.css" -> resource(exchange, SWAGGER + "swagger-ui.css", "text/css");
                    case "/swagger-ui/swagger-ui-bundle.js" ->
                            resource(exchange, SWAGGER + "swagger-ui-bundle.js", "text/javascript");
                    default -> Json.send(exchange, 404, Map.of("status", 404,
                            "message", "Маршрут не найден", "errors", Map.of()));
                }
            }
        });
        server.setExecutor(Executors.newFixedThreadPool(8, task -> {
            var thread = new Thread(task, "bridge360-http");
            thread.setDaemon(true);
            return thread;
        }));
        server.start();
        return server;
    }

    private static void health(HttpExchange exchange, Database db) throws IOException {
        try (var connection = db.open()) {
            if (connection.isValid(2)) {
                Json.send(exchange, 200, Map.of("status", "UP"));
                return;
            }
        } catch (SQLException ignored) {
        }
        Json.send(exchange, 503, Map.of("status", "DOWN"));
    }

    private static void resource(HttpExchange exchange, String file, String type) throws IOException {
        try (var stream = Bridge360Application.class.getResourceAsStream(file)) {
            if (stream == null) throw new IOException("Ресурс не найден " + file);
            exchange.getResponseHeaders().set("Content-Type", type);
            exchange.sendResponseHeaders(200, 0);
            stream.transferTo(exchange.getResponseBody());
        }
    }
}
