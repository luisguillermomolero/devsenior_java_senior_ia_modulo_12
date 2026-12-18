package devsenior.pedidos.adapters;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import devsenior.pedidos.application.Queries;
import devsenior.pedidos.domain.Order;
import devsenior.pedidos.domain.Status;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class HttpApi implements HttpHandler {
    private final Queries queries;
    private final String page;
    private final boolean diagnostics;
    private final BooleanSupplier ready;
    private final EventLog log;
    private final RequestMetrics metrics;
    private final Supplier<String> snapshot;

    public HttpApi(Queries queries, String page, boolean diagnostics, BooleanSupplier ready,
                   EventLog log, RequestMetrics metrics, Supplier<String> snapshot) {
        this.queries = queries;
        this.page = page;
        this.diagnostics = diagnostics;
        this.ready = ready;
        this.log = log;
        this.metrics = metrics;
        this.snapshot = snapshot;
    }

    @Override
    public void handle(HttpExchange exchange) {
        long start = System.nanoTime();
        String requestId = UUID.randomUUID().toString();
        String path = exchange.getRequestURI().getPath();
        String route = switch (path) {
            case "/", "/health", "/ready", "/metrics", "/api/orders", "/api/summary" -> path;
            default -> "unmatched";
        };
        boolean api = route.equals("/api/orders") || route.equals("/api/summary");
        String trace = "\"requestId\":" + Json.string(requestId) + ",\"route\":" + Json.string(route);
        try (exchange) {
            exchange.getResponseHeaders().set("X-Request-ID", requestId);
            if (api) {
                exchange.getResponseHeaders().set("Cache-Control", "no-store");
                log.write(EventLog.Level.DEBUG, "request_started", trace);
            }
            Response response;
            if (!exchange.getRequestMethod().equals("GET")) {
                exchange.getResponseHeaders().set("Allow", "GET");
                response = error(405, "METHOD_NOT_ALLOWED", requestId);
            } else {
                try {
                    response = dispatch(exchange, route, requestId);
                } catch (InvalidStatus ex) {
                    response = error(400, "INVALID_STATUS", requestId);
                } catch (IOException ex) {
                    logCause("data_read_failed", trace, ex);
                    response = error(503, "DATA_UNAVAILABLE", requestId);
                } catch (RuntimeException ex) {
                    logCause("unexpected_error", trace, ex);
                    response = error(500, "INTERNAL_ERROR", requestId);
                }
            }
            int status = response.status();
            try {
                send(exchange, status, response.type(), response.body());
            } catch (IOException ex) {
                log.write(EventLog.Level.INFO, "response_write_failed",
                        trace + ",\"exception\":" + Json.string(ex.getClass().getSimpleName()));
            } finally {
                long elapsed = System.nanoTime() - start;
                if (api) {
                    metrics.record(status, elapsed);
                }
                if (api || !route.equals("/metrics")) {
                    log.write(status >= 500 ? EventLog.Level.ERROR : EventLog.Level.INFO, "request_completed",
                            trace + ",\"status\":" + status + ",\"durationMicros\":" + elapsed / 1_000);
                }
            }
        }
    }

    private Response dispatch(HttpExchange exchange, String route, String requestId) throws IOException {
        return switch (route) {
            case "/" -> new Response(200, "text/html", page);
            case "/health" -> json(200, "{\"status\":\"UP\"}");
            case "/ready" -> ready.getAsBoolean()
                    ? json(200, "{\"status\":\"UP\"}")
                    : json(503, "{\"status\":\"DOWN\"}");
            case "/metrics" -> diagnostics ? json(200, snapshot.get())
                    : error(404, "NOT_FOUND", requestId);
            case "/api/orders" -> listing(status(exchange));
            case "/api/summary" -> summary(status(exchange));
            default -> error(404, "NOT_FOUND", requestId);
        };
    }

    private void logCause(String event, String trace, Exception ex) {
        var frames = ex.getStackTrace();
        String location = frames.length == 0 ? "unknown" : frames[0].toString();
        String sqlState = ex instanceof DataAccessException data
                ? ",\"sqlState\":" + Json.string(data.sqlState()) : "";
        log.write(EventLog.Level.ERROR, event, trace + ",\"exception\":"
                + Json.string(ex.getClass().getSimpleName()) + ",\"location\":" + Json.string(location) + sqlState);
    }

    private static Response error(int status, String code, String requestId) {
        return json(status, "{\"error\":" + Json.string(code) + ",\"requestId\":" + Json.string(requestId) + "}");
    }

    private Response listing(Status status) throws IOException {
        StringJoiner body = new StringJoiner(",", "{\"orders\":[", "]}");
        for (Order order : queries.list(status)) {
            body.add("{\"id\":" + order.id() + ",\"orderNumber\":" + Json.string(order.orderNumber())
                    + ",\"customer\":" + Json.string(order.customer())
                    + ",\"totalCents\":" + order.totalCents() + "}");
        }
        return json(200, body.toString());
    }

    private Response summary(Status status) throws IOException {
        Queries.Summary summary = queries.summarize(status);
        return json(200, "{\"count\":" + summary.count() + ",\"total\":" + summary.total() + "}");
    }

    private static Status status(HttpExchange exchange) {
        String query = exchange.getRequestURI().getRawQuery();
        if (query == null) {
            return Status.PAID;
        }
        return switch (query) {
            case "status=PAID" -> Status.PAID;
            case "status=PENDING" -> Status.PENDING;
            case "status=CANCELLED" -> Status.CANCELLED;
            default -> throw new InvalidStatus();
        };
    }

    private static Response json(int status, String body) {
        return new Response(status, "application/json", body);
    }

    private static void send(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private record Response(int status, String type, String body) {}
    private static final class InvalidStatus extends RuntimeException {}
}
