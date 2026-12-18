package devsenior.pedidos.adapters;

import java.time.Instant;

public final class EventLog {
    public enum Level { DEBUG, INFO, ERROR }

    private final Level threshold;

    public EventLog(Level threshold) {
        this.threshold = threshold;
    }

    public void write(Level level, String event, String fields) {
        if (level.ordinal() < threshold.ordinal()) {
            return;
        }
        System.out.println("{\"time\":" + Json.string(Instant.now().toString())
                + ",\"level\":" + Json.string(level.name()) + ",\"event\":" + Json.string(event)
                + (fields.isEmpty() ? "" : "," + fields) + "}");
    }
}
