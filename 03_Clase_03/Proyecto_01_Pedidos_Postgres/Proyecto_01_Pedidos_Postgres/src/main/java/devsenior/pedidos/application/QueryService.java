package devsenior.pedidos.application;

import devsenior.pedidos.domain.Order;
import devsenior.pedidos.domain.Status;
import java.io.IOException;
import java.util.List;

public final class QueryService implements Queries {
    private final Repository repository;

    public QueryService(Repository repository) {
        this.repository = repository;
    }

    @Override
    public List<Order> list(Status status) throws IOException {
        return repository.find(status);
    }

    @Override
    public Summary summarize(Status status) throws IOException {
        return repository.totals(status);
    }
}
