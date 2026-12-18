package devsenior.pedidos.adapters;

import devsenior.pedidos.application.Queries;
import devsenior.pedidos.application.Repository;
import devsenior.pedidos.domain.Order;
import devsenior.pedidos.domain.Status;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

public final class PostgresRepository implements Repository {
    private final Database database;
    private final LongAdder listingSql = new LongAdder();

    public PostgresRepository(Database database) {
        this.database = database;
    }

    @Override
    public List<Order> find(Status status) throws IOException {
        String sql = """
                SELECT a.id, a.order_number, b.name, a.total_cents
                FROM orders a JOIN customers b ON b.id = a.customer_id
                WHERE a.status = ?
                ORDER BY a.id
                """;
        try (var connection = database.open(); var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(2);
            statement.setString(1, status.name());
            listingSql.increment();
            try (var rows = statement.executeQuery()) {
                List<Order> result = new ArrayList<>();
                while (rows.next()) {
                    result.add(new Order(rows.getInt("id"), rows.getString("order_number"),
                            rows.getString("name"), rows.getLong("total_cents")));
                }
                return result;
            }
        } catch (SQLException ex) {
            throw new DataAccessException(ex);
        }
    }

    @Override
    public Queries.Summary totals(Status status) throws IOException {
        String sql = "SELECT COUNT(*), COALESCE(SUM(total_cents), 0) FROM orders WHERE status = ?";
        try (var connection = database.open(); var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(2);
            statement.setString(1, status.name());
            try (var rows = statement.executeQuery()) {
                rows.next(); // Una agregación sin GROUP BY siempre devuelve una fila.
                return new Queries.Summary(rows.getInt(1), rows.getLong(2));
            }
        } catch (SQLException ex) {
            throw new DataAccessException(ex);
        }
    }

    public boolean ready() {
        String sql = "SELECT 1 FROM orders CROSS JOIN customers LIMIT 1";
        try (var connection = database.open(); var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(2);
            try (var ignored = statement.executeQuery()) {
                return true;
            }
        } catch (SQLException ex) {
            return false;
        }
    }

    public long listingSql() {
        return listingSql.sum();
    }

}
