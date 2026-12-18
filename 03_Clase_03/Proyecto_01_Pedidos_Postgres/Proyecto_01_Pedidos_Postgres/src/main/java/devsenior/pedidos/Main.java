package devsenior.pedidos;

import com.sun.net.httpserver.HttpServer;
import devsenior.pedidos.adapters.Database;
import devsenior.pedidos.adapters.EventLog;
import devsenior.pedidos.adapters.HttpApi;
import devsenior.pedidos.adapters.Json;
import devsenior.pedidos.adapters.PostgresRepository;
import devsenior.pedidos.adapters.RequestMetrics;
import devsenior.pedidos.adapters.LegacyQueries;
import devsenior.pedidos.application.Queries;
import devsenior.pedidos.application.QueryService;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Main {
    public static void main(String[] args) throws IOException {
        var env = System.getenv();
        String host = env.getOrDefault("BIND_HOST", "127.0.0.1");
        int port = Integer.parseInt(env.getOrDefault("PORT", "8081"));
        boolean diagnostics = Boolean.parseBoolean(env.getOrDefault("LAB_DIAGNOSTICS", "false"));
        if (diagnostics && !host.equals("127.0.0.1")) {
            throw new IllegalArgumentException("LAB_DIAGNOSTICS requiere escucha local");
        }
        String mode = env.getOrDefault("APP_MODE", "refactored");
        switch (mode) {
            case "legacy", "refactored" -> {}
            default -> throw new IllegalArgumentException("APP_MODE inválido");
        }
        var log = new EventLog(EventLog.Level.valueOf(env.getOrDefault("LOG_LEVEL", "INFO")));
        var metrics = new RequestMetrics();
        var database = new Database(env);
        var repository = new PostgresRepository(database);
        if (!repository.ready()) {
            throw new IOException("PostgreSQL no está listo. Revise conexión, permisos y migraciones.");
        }
        String page;
        try (var stream = Objects.requireNonNull(Main.class.getResourceAsStream("/web/index.html"))) {
            page = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        Queries queries = mode.equals("legacy")
                ? new LegacyQueries(database) : new QueryService(repository);
        var accepting = new AtomicBoolean(true);
        HttpServer server = HttpServer.create(new InetSocketAddress(host, port), 64);
        var workers = Thread.ofPlatform().name("pedidos-http-", 1).factory();
        var executor = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(64), workers, new ThreadPoolExecutor.CallerRunsPolicy());
        server.setExecutor(executor);
        server.createContext("/", new HttpApi(queries, page, diagnostics,
                () -> accepting.get() && repository.ready(), log, metrics,
                () -> "{\"listingSql\":" + repository.listingSql()
                        + "," + metrics.jsonFields() + "}"));
        Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().unstarted(() -> {
            accepting.set(false);
            server.stop(2);
            executor.shutdownNow();
        }));
        server.start();
        log.write(EventLog.Level.INFO, "server_started", "\"port\":" + port
                + ",\"version\":" + Json.string(env.getOrDefault("APP_VERSION", "local"))
                + ",\"mode\":" + Json.string(mode));
    }
}
