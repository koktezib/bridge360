package com.bridge360;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;
import com.bridge360.analytics.AnalyticsRepository;
import com.bridge360.application.ApplicationRepository;
import com.bridge360.application.ApplicationService;
import com.bridge360.application.CreateApplicationRequest;
import com.bridge360.candidate.Candidate;
import com.bridge360.candidate.CandidateService;
import com.bridge360.common.ApiException;
import com.bridge360.common.Json;
import com.bridge360.company.CompanyRepository;
import com.bridge360.relocation.CreateRelocationRequest;
import com.bridge360.relocation.RelocationRepository;
import com.bridge360.relocation.RelocationService;
import com.bridge360.vacancy.CreateVacancyRequest;
import com.bridge360.vacancy.Vacancy;
import com.bridge360.vacancy.VacancyService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

final class ApiHandler implements HttpHandler {
    private static final Logger LOG = Logger.getLogger(ApiHandler.class.getName());
    private static final Pattern VACANCY = Pattern.compile("/api/vacancies/([^/]+)(/close|/applications\\.csv)?");
    private static final Pattern RELOCATION = Pattern.compile("/api/applications/([^/]+)/relocation(?:/([^/]+))?");
    private static final Pattern APPLICATIONS_CREATE = Pattern.compile("/api/applications/([^/]+)?");
    private static final Pattern APPLICATIONS_HAS_STARTED = Pattern.compile("/api/applications/([^/]+)(/hasStarted)?");
    private static final Pattern APPLICATIONS_LIST_FOR_VACANCY = Pattern.compile("/api/applications/([^/]+)(/listForVacancy)?");
    private static final Pattern APPLICATIONS_HISTORY = Pattern.compile("/api/applications/([^/]+)(/history)?");
    private static final int BODY_LIMIT = 65536;
    private final Database database;

    ApiHandler(Database database) {
        this.database = database;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            try {
                Actor actor = Actor.from(exchange.getRequestHeaders());
                byte[] body = exchange.getRequestBody().readNBytes(BODY_LIMIT + 1);
                if (body.length > BODY_LIMIT) throw new ApiException(413, "Слишком большой запрос");
                var response = database.transaction(conn -> route(exchange, conn, actor, body));
                if (response.location() != null) {
                    exchange.getResponseHeaders().set("Location", response.location());
                }
                if (response.body() instanceof CsvDownload csv) {
                    var headers = exchange.getResponseHeaders();
                    headers.set("Content-Type", "text/csv; charset=utf-8");
                    headers.set("Content-Disposition", "attachment; filename=" + csv.filename());
                    headers.set("Cache-Control", "no-store");
                    byte[] bytes = csv.content().getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(response.status(), bytes.length);
                    exchange.getResponseBody().write(bytes);
                } else {
                    Json.send(exchange, response.status(), response.body());
                }
            } catch (ApiException e) {
                Json.send(exchange, e.status(), Map.of("status", e.status(), "message", e.getMessage(),
                        "errors", e.errors()));
            } catch (SQLException | RuntimeException e) {
                LOG.log(Level.SEVERE, "Не удалось обработать запрос", e);
                Json.send(exchange, 500, Map.of("status", 500, "message", "Внутренняя ошибка сервиса",
                        "errors", Map.of()));
            }
        }
    }

    private Response route(HttpExchange exchange, Connection conn, Actor actor, byte[] body) throws SQLException {
        var companies = new CompanyRepository(conn);
        companies.checkExists(actor);
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if (path.equals("/api/analytics/summary")) {
            requireMethod(exchange, "GET");
            return Response.ok(new AnalyticsRepository(conn).summarize(actor.companyId()));
        }

        if (path.equals("/api/companies")) {
            requireMethod(exchange, "GET");
            return Response.ok(companies.list(actor));
        }

        var relocation = RELOCATION.matcher(path);
        if (relocation.matches()) {
            actor.requireRole(Role.RECRUITER);
            long applicationId = Actor.positiveId(relocation.group(1), "application_id");
            var items = new RelocationRepository(conn);
            if (relocation.group(2) == null) {
                requireMethod(exchange, "GET");
                if (!new ApplicationRepository(conn).exists(applicationId)) {
                    throw new ApiException(404, "Application not found");
                }
                return Response.ok(items.listForApplication(applicationId));
            }

            requireMethod(exchange, "PATCH");
            long itemId = Actor.positiveId(relocation.group(2), "item_id");
            var request = Json.parse(body);
            if (request == null || !request.isObject() || !request.path("completed").isBoolean()
                    || !request.path("completed").booleanValue()) {
                throw new ApiException(400, "Expected completed to be true");
            }
            var item = items.markCompleted(applicationId, itemId);
            if (item == null) throw new ApiException(404, "Relocation item not found");
            return Response.ok(item);
        }

        var vacancies = new VacancyService(conn);
        if (path.equals("/api/vacancies")) {
            if (method.equals("GET")) return Response.ok(vacancies.list(actor));
            if (!method.equals("POST")) throw methodError(exchange, "GET, POST");
            actor.requireRole(Role.COMPANY);
            String type = exchange.getRequestHeaders().getFirst("Content-Type");
            if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].strip())) {
                throw new ApiException(415, "Укажите Content-Type application/json");
            }
            var vacancy = vacancies.create(actor, CreateVacancyRequest.parse(Json.parse(body)));
            return new Response(201, vacancy, path + "/" + vacancy.vacancyId());
        }

        var match = VACANCY.matcher(path);
        if (match.matches()) {
            long id = Actor.positiveId(match.group(1), "ID вакансии");
            if (match.group(2) == null) {
                requireMethod(exchange, "GET");
                return Response.ok(vacancies.details(actor, id));
            }
            if (match.group(2).equals("/applications.csv")) {
                requireMethod(exchange, "GET");
                var details = vacancies.details(actor, id);
                var csv = new StringBuilder("application_id,candidate_id,status\r\n");
                for (var application : details.applications()) {
                    csv.append(application.applicationId()).append(',')
                            .append(application.candidate().candidateId()).append(',')
                            .append(application.status()).append("\r\n");
                }
                return Response.ok(new CsvDownload("vacancy-" + id + "-applications.csv", csv.toString()));
            }
            requireMethod(exchange, "PATCH");
            if (body.length != 0) throw new ApiException(400, "Закрытие вакансии не требует тела запроса");
            return Response.ok(vacancies.close(actor, id));
        }

        // applications endpoint
        var applications = new ApplicationService(conn);
        if (path.startsWith("/api/applications")) {
            match = APPLICATIONS_CREATE.matcher(path);
            if (match.matches()) {
                long id = Actor.positiveId(match.group(1), "ID вакансии");
                Vacancy vacancy = vacancies.get(actor, id);

                if (method.equals("POST")) {
                    try {
                        return Response.ok(applications.create(actor, vacancy.vacancyId(), CreateApplicationRequest.parse(Json.parse(body))));
                    } catch (SQLException sqlexc) {
                        if (sqlexc.getMessage().contains("applications_vacancy_id_candidate_id_key")) {
                            // предложение уже создано раннее
                            throw new ApiException(409, "Дубликат предложения для кандидата");
                        }
                    }
                } else {
                    throw new ApiException(405, "Метод не поддерживается для этого адреса");
                }
            }

            match = APPLICATIONS_HAS_STARTED.matcher(path);
            if (match.matches()) {
                long id = Actor.positiveId(match.group(1), "ID вакансии");
                Vacancy vacancy = vacancies.get(actor, id);

                if (method.equals("GET")) {
                    return Response.ok(applications.hasStarted(vacancy.vacancyId()));
                } else {
                    throw new ApiException(405, "Метод не поддерживается для этого адреса");
                }
            }

            match = APPLICATIONS_LIST_FOR_VACANCY.matcher(path);
            if (match.matches()) {
                long id = Actor.positiveId(match.group(1), "ID вакансии");
                Vacancy vacancy = vacancies.get(actor, id);

                if (method.equals("GET")) {
                    return Response.ok(applications.listForVacancy(vacancy.vacancyId()));
                } else {
                    throw new ApiException(405, "Метод не поддерживается для этого адреса");
                }
            }

            match = APPLICATIONS_HISTORY.matcher(path);
            if (match.matches()) {
                long id = Actor.positiveId(match.group(1), "ID вакансии");
                Vacancy vacancy = vacancies.get(actor, id);

                if (method.equals("GET")) {
                    return Response.ok(applications.history(vacancy.vacancyId()));
                } else {
                    throw new ApiException(405, "Метод не поддерживается для этого адреса");
                }
            }
        }

        // relocations endpoint
        var relocations = new RelocationService(conn);
        if (path.startsWith("/api/relocations")) {
            match = RELOCATION.matcher(path);
            if (match.matches()) {
                long id = Actor.positiveId(match.group(1), "ID предоложения");

                if (method.equals("GET")) {
                    return Response.ok(relocations.listForApplication(id));
                }
                if (method.equals("POST")) {
                    return Response.ok(relocations.create(actor, id, CreateRelocationRequest.parse(Json.parse(body))));
                }
            }
        }

        throw new ApiException(404, "Маршрут не найден");
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        if (!exchange.getRequestMethod().equals(method)) throw methodError(exchange, method);
    }

    private static ApiException methodError(HttpExchange exchange, String allowed) {
        exchange.getResponseHeaders().set("Allow", allowed);
        return new ApiException(405, "Метод не поддерживается для этого адреса");
    }

    private record CsvDownload(String filename, String content) {
    }

    private record Response(int status, Object body, String location) {
        static Response ok(Object body) {
            return new Response(200, body, null);
        }
    }
}
