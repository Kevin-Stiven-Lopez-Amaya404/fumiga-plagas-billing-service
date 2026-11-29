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

    /** Contratos de customers-service (el administrador que genera las facturas los lee con su sesion). */
    public interface ContractsSource {
        List<ContractInfo> activeContracts();
    }

    public record ContractInfo(UUID customerId, String customerName, String nit, String planName, long monthlyFeeCop,
                               LocalDate startsOn, LocalDate endsOn) {}

    public interface InvoiceRepository {
        void insert(Invoice invoice);

        void updateStatus(Invoice invoice);

        Optional<Invoice> findById(UUID id);

        boolean exists(UUID customerId, LocalDate period);

        List<Invoice> search(LocalDate period, UUID customerId);

        long nextSequence();

        void addPayment(Payment payment);

        List<Payment> payments(UUID invoiceId);

        /** Total pagado por factura (las que no tienen pagos no aparecen). */
        Map<UUID, Long> paidByInvoice(Collection<UUID> invoiceIds);
    }

    public enum Method { TRANSFER, CASH, CHECK, CARD }

    public record Payment(UUID id, UUID invoiceId, long amountCop, LocalDate paidOn, Method method, String reference) {}

    public interface EventPublisher {
        void publish(String type, Map<String, Object> data);
    }
}
