package devsenior.pedidos.adapters;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;

/** Construye conexiones de laboratorio a partir de configuración externa. */
public final class Database {
    private final String jdbcUrl;
    private final Properties properties;

    public Database(Map<String, String> env) {
        String host = env.getOrDefault("PGHOST", "127.0.0.1");
        String port = env.getOrDefault("PGPORT", "5432");
        String name = env.getOrDefault("PGDATABASE", "devsenior_pedidos");
        jdbcUrl = "jdbc:postgresql://" + host + ":" + port + "/" + name;
        properties = new Properties();
        properties.setProperty("user", env.getOrDefault("PGUSER", "devsenior"));
        properties.setProperty("password", env.getOrDefault("PGPASSWORD", "devsenior_local"));
        properties.setProperty("sslmode", env.getOrDefault("PGSSLMODE", "prefer"));
        properties.setProperty("connectTimeout", "2");
        properties.setProperty("socketTimeout", "5");
        properties.setProperty("ApplicationName", "devsenior_pedidos");
    }

    public Connection open() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, properties);
    }
}
