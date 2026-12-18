import devsenior.pedidos.application.Queries;
import devsenior.pedidos.application.QueryService;
import devsenior.pedidos.application.Repository;
import devsenior.pedidos.domain.Order;
import devsenior.pedidos.domain.Status;
import java.util.List;

public final class QueryServiceCheck {
    public static void main(String[] args) throws Exception {
        Order order = new Order(1, "PED-001", "Cliente de prueba", 2000);
        Repository repository = new Repository() {
            @Override
            public List<Order> find(Status status) {
                return status == Status.PAID ? List.of(order) : List.of();
            }

            @Override
            public Queries.Summary totals(Status status) {
                return status == Status.PAID
                        ? new Queries.Summary(1, 2000) : new Queries.Summary(0, 0);
            }
        };
        var service = new QueryService(repository);
        if (!service.list(Status.PAID).equals(List.of(order))
                || !service.summarize(Status.PAID).equals(new Queries.Summary(1, 2000))
                || !service.list(Status.CANCELLED).isEmpty()) {
            throw new AssertionError("Contrato del caso de uso incumplido");
        }
        System.out.println("Puerto de persistencia comprobado sin conexión JDBC.");
    }
}
