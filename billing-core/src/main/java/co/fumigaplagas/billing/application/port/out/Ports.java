package co.fumigaplagas.billing.application.port.out;

import co.fumigaplagas.billing.domain.model.Invoice;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Puertos de salida del dominio billing. */
public final class Ports {
    private Ports() {}

    /**
     * La orden (operations) y su cliente (customers), leidos con un token de servicio. Vacio si la orden no existe, no esta
     * FINALIZADA o no tiene valor: entonces no hay nada que cobrar todavia.
     */
    public interface ServiceSource {
        Optional<Invoice.Charge> chargeFor(UUID orderId);
    }

    public interface InvoiceRepository {
        void insert(Invoice invoice);

        void updateStatus(Invoice invoice);

        Optional<Invoice> findById(UUID id);

        /** Hay una cuenta no anulada de esa orden. */
        boolean existsForOrder(UUID orderId);

        /** Cuentas cuyo mes de servicio (period) esta entre from y to, ambos el primer dia del mes. */
        List<Invoice> byPeriod(LocalDate from, LocalDate to);

        /** Pagos recibidos entre esas fechas, con el cliente de su cuenta. */
        List<PaymentRow> paymentsBetween(LocalDate from, LocalDate to);

        List<Invoice> search(LocalDate period, UUID customerId);

        long nextSequence();

        void addPayment(Payment payment);

        List<Payment> payments(UUID invoiceId);

        /** Total pagado por factura (las que no tienen pagos no aparecen). */
        Map<UUID, Long> paidByInvoice(Collection<UUID> invoiceIds);
    }

    public enum Method { TRANSFER, CASH, CHECK, CARD }

    public record Payment(UUID id, UUID invoiceId, long amountCop, LocalDate paidOn, Method method, String reference) {}

    public record PaymentRow(LocalDate paidOn, long amountCop, UUID customerId, String customerName, String customerKind) {}

    public interface EventPublisher {
        void publish(String type, Map<String, Object> data);
    }
}
