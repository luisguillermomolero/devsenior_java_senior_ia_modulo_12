package devsenior.pedidos.domain;

public record Order(int id, String orderNumber, String customer, long totalCents) {
}
