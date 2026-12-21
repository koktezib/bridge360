package com.bridge360;

import com.bridge360.access.Actor;
import com.bridge360.access.Role;
import com.bridge360.analytics.AnalyticsRepository;
import com.bridge360.application.ApplicationService;
import com.bridge360.application.ChangeStatusRequest;
import com.bridge360.application.CreateApplicationRequest;
import com.bridge360.candidate.CandidateMatch;
import com.bridge360.candidate.CandidateRepository;
import com.bridge360.candidate.CreateCandidateRequest;
import com.bridge360.common.ApiException;
import com.bridge360.common.Json;
import com.bridge360.company.CompanyRepository;
import com.bridge360.relocation.RelocationService;
import com.bridge360.vacancy.CreateVacancyRequest;
import com.bridge360.vacancy.VacancyService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

final class ApiHandler implements HttpHandler {
    private static final Logger LOG = Logger.getLogger(ApiHandler.class.getName());
    private static final Pattern VACANCY = Pattern.compile("/api/vacancies/([^/]+)(/close|/matches|/applications\\.csv)?");
    private static final Pattern CANDIDATE = Pattern.compile("/api/candidates/([^/]+)");
    private static final Pattern RELOCATION = Pattern.compile("/api/applications/([^/]+)/relocation(?:/([^/]+))?");
    private static final Pattern RELOCATION_LIST = Pattern.compile("/api/relocations/([^/]+)");
    private static final Pattern APPLICATION = Pattern.compile(
            "/api/applications/([^/]+)(?:/(hasStarted|listForVacancy|history|status))?");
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
        var alias = RELOCATION_LIST.matcher(path);
        boolean checklist = relocation.matches();
        if (checklist || alias.matches()) {
            actor.requireRole(Role.RECRUITER);
            long applicationId = Actor.positiveId(checklist ? relocation.group(1) : alias.group(1), "application_id");
            var service = new RelocationService(conn);
            if (!checklist || relocation.group(2) == null) {
                requireMethod(exchange, "GET");
                return Response.ok(service.listForApplication(actor, applicationId));
            }
            requireMethod(exchange, "PATCH");
            long itemId = Actor.positiveId(relocation.group(2), "item_id");
            var request = Json.parse(body);
            if (request == null || !request.isObject() || request.size() != 1
                    || !request.path("completed").booleanValue()) {
                throw new ApiException(400, "Передайте поле completed со значением true");
            }
            return Response.ok(service.markCompleted(actor, applicationId, itemId));
        }

        var candidates = new CandidateRepository(conn);
        if (path.equals("/api/candidates")) {
            requireMethod(exchange, "POST");
            actor.requireRole(Role.RECRUITER);
            var candidate = candidates.insert(CreateCandidateRequest.parse(Json.parse(body)));
            return new Response(201, candidate, path + "/" + candidate.candidateId());
        }
        var candidatePath = CANDIDATE.matcher(path);
        if (candidatePath.matches()) {
            requireMethod(exchange, "GET");
            long id = Actor.positiveId(candidatePath.group(1), "candidate_id");
            var candidate = candidates.find(id);
            if (actor.role() == Role.COMPANY && candidates.findForCompany(id, actor.companyId()).isEmpty()) {
                throw new ApiException(403, "Candidate has not been proposed to this company");
            }
            return Response.ok(candidate);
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
            if (match.group(2).equals("/matches")) {
                requireMethod(exchange, "GET");
                actor.requireRole(Role.RECRUITER);
                var vacancy = vacancies.get(actor, id);
                if (!"open".equals(vacancy.status())) throw new ApiException(409, "Vacancy is closed");
                return Response.ok(candidates.list().stream()
                        .map(candidate -> CandidateMatch.evaluate(candidate, vacancy))
                        .sorted(Comparator.comparingInt(CandidateMatch::score).reversed()
                                .thenComparingLong(result -> result.candidate().candidateId()))
                        .toList());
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

        var application = APPLICATION.matcher(path);
        if (application.matches()) {
            var service = new ApplicationService(conn);
            String action = application.group(2);
            if (action == null) {
                requireMethod(exchange, "POST");
                actor.requireRole(Role.RECRUITER);
                long vacancyId = Actor.positiveId(application.group(1), "vacancy_id");
                return Response.ok(service.create(actor, vacancyId, CreateApplicationRequest.parse(Json.parse(body))));
            }
            if (action.equals("status")) {
                requireMethod(exchange, "PATCH");
                long applicationId = Actor.positiveId(application.group(1), "application_id");
                var change = ChangeStatusRequest.parse(Json.parse(body));
                return Response.ok(service.changeStatus(actor, applicationId, change));
            }

            requireMethod(exchange, "GET");
            if (action.equals("history")) {
                long applicationId = Actor.positiveId(application.group(1), "application_id");
                return Response.ok(service.history(actor, applicationId));
            }
            long vacancyId = Actor.positiveId(application.group(1), "vacancy_id");
            return Response.ok(action.equals("hasStarted")
                    ? service.hasStarted(actor, vacancyId)
                    : service.listForVacancy(actor, vacancyId));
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
