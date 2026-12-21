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
import java.util.List;

import static java.net.http.HttpRequest.BodyPublishers.noBody;
import static java.net.http.HttpRequest.BodyPublishers.ofString;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql:.+")
class VacancyApiTest {
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String VACANCIES = "/api/vacancies";
    private static final String APPLICATIONS = "/api/applications/";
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

    @Test
    void recruiterCanCompleteChecklistAfterClosingVacancyAndRestart() throws Exception {
        long vacancyId = vacancy(1);
        long applicationId = application(vacancyId, candidate("Relocation test"), "started");
        db.transaction(connection -> {
            new com.bridge360.relocation.RelocationRepository(connection).createChecklist(applicationId);
            return null;
        });

        String path = "/api/applications/" + applicationId + "/relocation";
        var checklist = send(recruiter(path), 200);
        assertEquals(4, checklist.size());
        for (var item : checklist) assertFalse(item.get("completed").booleanValue());
        String itemPath = path + "/" + checklist.get(0).get("item_id").asLong();
        String completed = "{\"completed\":true}";
        send(company(path, 1), 403);
        send(company(itemPath, 1).method("PATCH", ofString(completed)), 403);
        close(vacancyId, 200);
        var updated = send(recruiter(itemPath).method("PATCH", ofString(completed)), 200);
        assertTrue(updated.get("completed").booleanValue());
        assertEquals(updated, send(recruiter(itemPath).method("PATCH", ofString(completed)), 200));

        stop();
        start();
        var persisted = send(recruiter(path), 200);
        assertEquals(4, persisted.size());
        assertEquals(updated, persisted.get(0));
    }

    @Test
    void analyticsCountsCurrentStatusesInTheRequestedScope() throws Exception {
        String path = "/api/analytics/summary";
        var beforeAll = send(recruiter(path), 200);
        var beforeOwner = send(company(path, 1), 200);
        var beforeOther = send(company(path, 2), 200);

        long vacancyId = vacancy(1);
        application(vacancyId, candidate("Analytics test"), "started");
        close(vacancyId, 200);

        var afterAll = send(recruiter(path), 200);
        var afterOwner = send(company(path, 1), 200);
        for (String counter : new String[]{"/vacancies/closed", "/applications/started"}) {
            assertEquals(beforeAll.at(counter).asLong() + 1, afterAll.at(counter).asLong());
            assertEquals(beforeOwner.at(counter).asLong() + 1, afterOwner.at(counter).asLong());
        }
        assertEquals(2, afterAll.get("vacancies").size());
        assertEquals(5, afterAll.get("applications").size());
        assertEquals(beforeOther, send(company(path, 2), 200));
    }

    @Test
    void csvIncludesCurrentStatusAndRejectsOtherCompanies() throws Exception {
        long vacancyId = vacancy(1);
        long candidateId = candidate("CSV test");
        long applicationId = application(vacancyId, candidateId, "accepted");
        String path = VACANCIES + "/" + vacancyId + "/applications.csv";
        var export = HTTP.send(recruiter(path).build(), HttpResponse.BodyHandlers.ofString());

        assertEquals(200, export.statusCode());
        assertEquals("text/csv; charset=utf-8", export.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("attachment; filename=vacancy-" + vacancyId + "-applications.csv",
                export.headers().firstValue("Content-Disposition").orElseThrow());
        assertEquals("application_id,candidate_id,status\r\n"
                + applicationId + "," + candidateId + ",accepted\r\n", export.body());
        assertEquals(export.body(), HTTP.send(company(path, 1).build(),
                HttpResponse.BodyHandlers.ofString()).body());
        send(company(path, 2), 403);
    }

    @Test
    void onlyRecruiterCanProposeAnExistingCandidateOnce() throws Exception {
        long vacancyId = vacancy(1);
        long candidateId = candidate("Елена");
        String path = APPLICATIONS + vacancyId;
        var body = JSON.createObjectNode().put("candidate_id", candidateId);
        send(post(company(path, 1), body.toString()), 403);
        send(post(recruiter(path), body.deepCopy().put("status", "started").toString()), 400);
        send(post(recruiter(path), body.deepCopy().put("candidate_id", candidateId + 0.5).toString()), 400);
        send(post(recruiter(path), body.deepCopy().put("candidate_id", Long.MAX_VALUE).toString()), 404);
        send(post(recruiter(APPLICATIONS + Long.MAX_VALUE), body.toString()), 404);

        long id = propose(vacancyId, candidateId);
        send(post(recruiter(path), body.put("status", "proposed").toString()), 409);
        var list = send(company(path + "/listForVacancy", 1), 200);
        assertEquals(1, list.size());
        assertEquals(id, list.at("/0/application_id").asLong());
        assertEquals(1, send(recruiter(APPLICATIONS + id + "/history"), 200).size());
    }

    @Test
    void offerCreatesOneChecklistAndRecordsTheHiringSteps() throws Exception {
        long vacancyId = vacancy(1);
        String path = APPLICATIONS + propose(vacancyId, candidate("Борис"));
        String status = path + "/status";
        String relocation = path + "/relocation";
        change(company(status, 1), "offer_confirmed", 409);
        change(company(status, 1), "accepted", 200);
        change(recruiter(status), "offer_confirmed", 403);
        assertEquals(0, send(recruiter(relocation), 200).size());
        change(company(status, 1), "offer_confirmed", 200);
        var items = send(recruiter(relocation), 200);
        assertEquals(List.of("Разрешение на работу", "Виза", "Жильё", "Первичное обустройство"),
                items.findValuesAsText("title"));
        for (var item : items) assertFalse(item.get("completed").booleanValue());
        var history = send(recruiter(path + "/history"), 200);
        change(company(status, 1), "offer_confirmed", 409);
        assertEquals(items, send(recruiter(relocation), 200));
        assertEquals(history, send(recruiter(path + "/history"), 200));
        change(company(status, 1), "started", 403);
        change(recruiter(status), "started", 200);
        close(vacancyId, 200);
        var events = send(company(path + "/history", 1), 200);
        assertEquals(List.of("proposed", "accepted", "offer_confirmed", "started"),
                events.findValuesAsText("new_status"));
        assertEquals(List.of("recruiter", "company", "company", "recruiter"),
                events.findValuesAsText("actor_role"));
    }

    @Test
    void rejectionRequiresAReasonAndIsFinal() throws Exception {
        String path = APPLICATIONS + propose(vacancy(2), candidate("София"));
        String status = path + "/status";
        change(company(status, 2), "rejected", 400);
        var body = JSON.createObjectNode().put("status", "rejected");
        send(patch(company(status, 2), body.put("reason", "  ").toString()), 400);
        send(patch(company(status, 2), body.put("reason", "Недостаточно опыта").toString()), 200);
        change(company(status, 2), "accepted", 409);
        var history = send(company(path + "/history", 2), 200);
        assertEquals(2, history.size());
        assertEquals("proposed", history.at("/1/previous_status").asText());
        assertEquals("rejected", history.at("/1/new_status").asText());
        assertEquals("Недостаточно опыта", history.at("/1/note").asText());
        assertEquals(2, history.at("/1/actor_company_id").asLong());
    }

    @Test
    void historyAndDecisionsBelongToTheOwnerOfTheActualVacancy() throws Exception {
        long vacancyId = vacancy(1);
        send(company(APPLICATIONS + vacancyId + "/listForVacancy", 2), 403);
        send(company(APPLICATIONS + vacancyId + "/hasStarted", 2), 403);
        for (String name : List.of("Денис", "Нина")) {
            long id = propose(vacancyId, candidate(name));
            String path = APPLICATIONS + id;
            send(company(path + "/history", 2), 403);
            change(company(path + "/status", 2), "accepted", 403);
            var history = send(company(path + "/history", 1), 200);
            assertEquals(1, history.size());
            assertEquals(id, history.at("/0/application_id").asLong());
        }
    }

    @Test
    void closedVacancyRejectsProposalsAndStatusChanges() throws Exception {
        long vacancyId = vacancy(1);
        application(vacancyId, candidate("Олег"), "started");
        String path = APPLICATIONS + propose(vacancyId, candidate("Роман"));
        close(vacancyId, 200);
        var before = send(recruiter(VACANCIES + "/" + vacancyId), 200);
        String body = JSON.createObjectNode().put("candidate_id", candidate("Яна")).toString();
        send(post(recruiter(APPLICATIONS + vacancyId), body), 409);
        change(company(path + "/status", 1), "accepted", 409);
        assertEquals(before, send(recruiter(VACANCIES + "/" + vacancyId), 200));
        assertEquals(1, send(recruiter(path + "/history"), 200).size());
    }

    private static long propose(long vacancyId, long candidateId) throws Exception {
        String body = JSON.createObjectNode().put("candidate_id", candidateId).toString();
        var created = send(post(recruiter(APPLICATIONS + vacancyId), body), 200);
        assertEquals("proposed", created.get("status").asText());
        assertEquals(vacancyId, created.get("vacancy_id").asLong());
        assertEquals(candidateId, created.get("candidate_id").asLong());
        assertEquals(candidateId, created.at("/candidate/candidate_id").asLong());
        return created.get("application_id").asLong();
    }

    private static HttpRequest.Builder patch(HttpRequest.Builder request, String body) {
        return request.header("Content-Type", "application/json").method("PATCH", ofString(body));
    }

    private static void change(HttpRequest.Builder request, String status, int expected) throws Exception {
        var result = send(patch(request, JSON.createObjectNode().put("status", status).toString()), expected);
        if (expected == 200) assertEquals(status, result.get("status").asText());
    }

    @Test
    void createsCandidateAndScopesCardToCompaniesWithProposals() throws Exception {
        String path = "/api/candidates";
        String payload = """
                {"name":"Matching test","specialization":" java ","experience_years":0,"salary_expectation":100.5}
                """;
        send(post(company(path, 1), payload), 403);
        send(post(recruiter(path), payload.replace("100.5", "0")), 400);
        var created = send(post(recruiter(path), payload), 201);
        long id = created.get("candidate_id").asLong();
        assertTrue(id > 0);
        assertEquals("java", created.get("specialization").asText());
        assertEquals(created, send(recruiter(path + "/" + id), 200));
        send(company(path + "/" + id, 1), 403);
        application(vacancy(1), id, "proposed");
        assertEquals(created, send(company(path + "/" + id, 1), 200));
        send(company(path + "/" + id, 2), 403);
    }

    @Test
    void matchesOpenVacancyAndOrdersEqualScoresByCandidateId() throws Exception {
        long vacancyId = vacancy(1);
        long first = candidate("Match first");
        long second = candidate("Match second");
        String path = VACANCIES + "/" + vacancyId + "/matches";
        send(company(path, 1), 403);
        var matches = send(recruiter(path), 200);
        long previousId = 0;
        int previousScore = 4;
        var matched = new java.util.ArrayList<Long>();
        for (var match : matches) {
            long id = match.at("/candidate/candidate_id").asLong();
            int score = match.get("score").asInt();
            assertTrue(score < previousScore || (score == previousScore && id > previousId));
            previousScore = score;
            previousId = id;
            if (id == first || id == second) {
                matched.add(id);
                assertEquals(3, score);
                assertEquals(3, match.get("criteria").size());
            }
        }
        assertEquals(java.util.List.of(first, second), matched);
        application(vacancyId, first, "started");
        close(vacancyId, 200);
        send(recruiter(path), 409);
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
