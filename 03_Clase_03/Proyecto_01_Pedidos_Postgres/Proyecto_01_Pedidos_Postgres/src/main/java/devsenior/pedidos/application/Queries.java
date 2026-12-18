package devsenior.pedidos.application;

import devsenior.pedidos.domain.Order;
import devsenior.pedidos.domain.Status;
import java.io.IOException;
import java.util.List;

public interface Queries {
    record Summary(int count, long total) {}

    List<Order> list(Status status) throws IOException;
    Summary summarize(Status status) throws IOException;
}
