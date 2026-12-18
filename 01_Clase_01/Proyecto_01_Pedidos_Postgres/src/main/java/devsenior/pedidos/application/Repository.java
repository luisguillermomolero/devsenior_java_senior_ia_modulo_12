package devsenior.pedidos.application;

import devsenior.pedidos.domain.Order;
import devsenior.pedidos.domain.Status;
import java.io.IOException;
import java.util.List;

public interface Repository {
    List<Order> find(Status status) throws IOException;
    Queries.Summary totals(Status status) throws IOException;
}
