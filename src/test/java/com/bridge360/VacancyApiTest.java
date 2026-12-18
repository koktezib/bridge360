package com.bridge360;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Duration;

import static java.net.http.HttpRequest.BodyPublishers.noBody;
import static java.net.http.HttpRequest.BodyPublishers.ofString;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql:.+")
class VacancyApiTest {
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String VACANCIES = "/api/vacancies";
    private static final String VACANCY = """
            {
              "title": "Java-разработчик",
              "specialization": "Java",
              "min_experience_years": 0,
              "salary_budget_max": 175000.25
            }
            """;

    private static Database db;
    private static HttpServer server;

    @BeforeAll
    static void start() throws Exception {
        db = new Database(System.getenv("TEST_DB_URL"),
                System.getenv().getOrDefault("TEST_DB_USER", "tester"),
                System.getenv().getOrDefault("TEST_DB_PASSWORD", "test_only"));
        db.migrate();
        server = Bridge360Application.start(db, 0);
    }

    @AfterAll
    static void stop() {
        if (server != null) server.stop(0);
    }

    @Test
    void companyCreatesAndReadsOpenVacancy() throws Exception {
        long id = vacancy(1);
        JsonNode card = send(company(VACANCIES + "/" + id, 1), 200);
        assertEquals(id, card.get("vacancy_id").asLong());
        assertEquals(1, card.get("company_id").asLong());
        assertEquals("open", card.get("status").asText());
        assertEquals("Java-разработчик", card.get("title").asText());
        assertEquals("Java", card.get("specialization").asText());
        assertEquals(0, card.get("min_experience_years").asInt());
        assertEquals(175000.25, card.get("salary_budget_max").doubleValue());
        assertEquals(JSON.createArrayNode(), card.get("applications"));
    }

    @Test
    void invalidOrUnauthorizedRequestsDoNotCreateVacancies() throws Exception {
        long before = query("SELECT count(*) FROM vacancies");
        send(post(request(VACANCIES).header("X-Role", "company"), VACANCY), 400);
        send(post(company(VACANCIES, Long.MAX_VALUE), VACANCY), 404);
        send(post(recruiter(VACANCIES), VACANCY), 403);
        var input = JSON.readValue(VACANCY, ObjectNode.class);
        var fractional = input.deepCopy().put("min_experience_years", 1.5);
        var forged = input.put("company_id", 2);
        send(post(company(VACANCIES, 1), fractional.toString()), 400);
        send(post(company(VACANCIES, 1), forged.toString()), 400);
        assertEquals(before, query("SELECT count(*) FROM vacancies"));
    }

    @Test
    void companiesSeeOnlyTheirVacanciesAndProposals() throws Exception {
        long first = vacancy(1);
        long second = vacancy(2);
        long person = candidate("Полина");
        long proposal = application(first, person, "proposed");
        application(second, candidate("Артём"), "accepted");

        var own = send(company(VACANCIES, 1), 200);
        assertTrue(own.findValuesAsText("vacancy_id").contains(Long.toString(first)));
        for (var row : own) assertEquals(1, row.get("company_id").asLong());
        var all = send(recruiter(VACANCIES), 200).findValuesAsText("vacancy_id");
        assertTrue(all.contains(Long.toString(first)) && all.contains(Long.toString(second)));

        String path = VACANCIES + "/" + first;
        var proposals = send(company(path, 1), 200).get("applications");
        assertEquals(1, proposals.size());
        assertEquals(proposal, proposals.get(0).get("application_id").asLong());
        assertEquals("proposed", proposals.get(0).get("status").asText());
        assertEquals(person, proposals.get(0).get("candidate").get("candidate_id").asLong());
        assertFalse(send(company(path, 2), 403).has("applications"));
        send(recruiter(VACANCIES + "/" + Long.MAX_VALUE), 404);
    }

    @Test
    void cannotCloseBeforeSomeoneStartsOnThisVacancy() throws Exception {
        long id = vacancy(1);
        application(id, candidate("Мария"), "offer_confirmed");
        application(vacancy(1), candidate("Сергей"), "started");
        String path = VACANCIES + "/" + id;
        var before = send(recruiter(path), 200);
        close(id, 409);
        assertEquals(before, send(recruiter(path), 200));
    }

    @Test
    void onlyRecruiterCanCloseOnceAndResultSurvivesRestart() throws Exception {
        long id = vacancy(1);
        application(id, candidate("Ирина"), "started");
        String path = VACANCIES + "/" + id;
        send(company(path + "/close", 1).method("PATCH", noBody()), 403);
        assertEquals("closed", close(id, 200).get("status").asText());
        var closed = send(company(path, 1), 200);
        assertEquals("closed", closed.get("status").asText());
        assertEquals("started", closed.at("/applications/0/status").asText());
        close(id, 409);

        stop();
        start();
        assertEquals(closed, send(company(path, 1), 200));
    }

    @Test
    void closedVacancyFreezesApplicationsButAllowsRelocation() throws Exception {
        long id = vacancy(2);
        long started = application(id, candidate("Александр"), "started");
        long proposed = application(id, candidate("Ольга"), "proposed");
        long item = query("""
                INSERT INTO relocation_items (application_id, item_order, title)
                VALUES (?, 1, 'виза') RETURNING id
                """, started);
        close(id, 200);
        long another = candidate("Николай");
        SQLException insert = assertThrows(SQLException.class, () -> application(id, another, "proposed"));
        assertEquals("23514", insert.getSQLState());
        SQLException update = assertThrows(SQLException.class, () -> query(
                "UPDATE applications SET status = 'accepted' WHERE id = ? RETURNING id", proposed));
        assertEquals("23514", update.getSQLState());
        assertEquals(2, query("SELECT count(*) FROM applications WHERE vacancy_id = ?", id));
        assertEquals(proposed, query("SELECT id FROM applications WHERE id = ? AND status = 'proposed'", proposed));
        assertEquals(item, query("UPDATE relocation_items SET completed = TRUE WHERE id = ? RETURNING id", item));
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + server.getAddress().getPort() + path))
                .timeout(Duration.ofSeconds(10));
    }

    private static HttpRequest.Builder company(String path, long id) {
        return request(path).headers("X-Role", "company", "X-Company-Id", Long.toString(id));
    }

    private static HttpRequest.Builder recruiter(String path) {
        return request(path).header("X-Role", "recruiter");
    }

    private static HttpRequest.Builder post(HttpRequest.Builder request, String body) {
        return request.header("Content-Type", "application/json").POST(ofString(body));
    }

    private static JsonNode send(HttpRequest.Builder builder, int expected) throws Exception {
        HttpRequest request = builder.build();
        var response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, response.statusCode(), () -> request + ": " + response.body());
        JsonNode body = JSON.readTree(response.body());
        if (expected >= 400) {
            assertEquals(expected, body.get("status").asInt());
            assertFalse(body.get("message").asText().isBlank());
            assertTrue(body.get("errors").isObject());
        }
        return body;
    }

    private static JsonNode close(long id, int expected) throws Exception {
        return send(recruiter(VACANCIES + "/" + id + "/close").method("PATCH", noBody()), expected);
    }

    private static long vacancy(long companyId) throws Exception {
        var created = send(post(company(VACANCIES, companyId), VACANCY), 201);
        assertEquals("open", created.get("status").asText());
        return created.get("vacancy_id").asLong();
    }

    private static long candidate(String name) throws SQLException {
        return query("""
                INSERT INTO candidates (full_name, specialization, experience_years, expected_salary)
                VALUES (?, 'Java', 3, 150000) RETURNING id
                """, name);
    }

    private static long application(long vacancy, long candidate, String status) throws SQLException {
        return query("""
                INSERT INTO applications (vacancy_id, candidate_id, status)
                VALUES (?, ?, ?) RETURNING id
                """, vacancy, candidate, status);
    }

    private static long query(String sql, Object... args) throws SQLException {
        try (var connection = db.open(); var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            try (var rows = statement.executeQuery()) {
                assertTrue(rows.next(), sql);
                return rows.getLong(1);
            }
        }
    }
}
