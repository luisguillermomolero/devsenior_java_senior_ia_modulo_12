package devsenior.pedidos.adapters;

import java.io.IOException;
import java.sql.SQLException;

public final class DataAccessException extends IOException {
    private final String sqlState;

    public DataAccessException(SQLException cause) {
        super("Falló una operación con PostgreSQL", cause);
        this.sqlState = cause.getSQLState();
    }

    public String sqlState() {
        return sqlState == null ? "unknown" : sqlState;
    }
}
