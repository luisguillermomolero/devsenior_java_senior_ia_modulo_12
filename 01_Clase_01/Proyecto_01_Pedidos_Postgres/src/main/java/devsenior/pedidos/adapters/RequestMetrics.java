package devsenior.pedidos.adapters;

import java.util.concurrent.atomic.LongAdder;

public final class RequestMetrics {
    private final LongAdder requests = new LongAdder();
    private final LongAdder clientErrors = new LongAdder();
    private final LongAdder serverErrors = new LongAdder();
    private final LongAdder durationMicros = new LongAdder();

    public void record(int status, long elapsedNanos) {
        if (status >= 500) {
            serverErrors.increment();
        } else if (status >= 400) {
            clientErrors.increment();
        }
        durationMicros.add(elapsedNanos / 1_000);
        requests.increment();
    }

    public String jsonFields() {
        return "\"apiRequests\":" + requests.sum() + ",\"api4xx\":" + clientErrors.sum()
                + ",\"api5xx\":" + serverErrors.sum() + ",\"apiDurationMicrosTotal\":" + durationMicros.sum();
    }
}
