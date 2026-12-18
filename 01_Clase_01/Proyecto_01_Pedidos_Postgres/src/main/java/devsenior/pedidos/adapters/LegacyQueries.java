package devsenior.pedidos.adapters;

import devsenior.pedidos.application.Queries;
import devsenior.pedidos.domain.Order;
import devsenior.pedidos.domain.Status;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Versión inicial para auditar. Mezcla consultas, filtrado y presentación. */
public final class LegacyQueries implements Queries {
    private final Database database;

    public LegacyQueries(Database database) {
        this.database = database;
    }

    @Override
    public List<Order> list(Status status) throws IOException {
        String sql = "SELECT a.*, c.name FROM orders a JOIN customers c "
                + "ON c.id = a.customer_id ORDER BY a.id";
        try (var connection = database.open();
             var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            List<Order> result = new ArrayList<>();
            while (rows.next()) {
                if (rows.getString("status").equals(status.name())) {
                    result.add(new Order(rows.getInt("id"), rows.getString("order_number"),
                            rows.getString("name"), rows.getLong("total_cents")));
                }
            }
            return result;
        } catch (SQLException ex) {
            throw new DataAccessException(ex);
        }
    }

    @Override
    public Summary summarize(Status status) throws IOException {
        try (var connection = database.open();
             var statement = connection.prepareStatement("SELECT status, total_cents FROM orders");
             var rows = statement.executeQuery()) {
            int count = 0;
            long total = 0;
            while (rows.next()) {
                if (rows.getString("status").equals(status.name())) {
                    count++;
                    total += rows.getLong("total_cents");
                }
            }
            return new Summary(count, total);
        } catch (SQLException ex) {
            throw new DataAccessException(ex);
        }
    }
}
