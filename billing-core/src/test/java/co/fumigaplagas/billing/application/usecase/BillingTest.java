package co.fumigaplagas.billing.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.fumigaplagas.billing.application.port.out.Ports.ContractInfo;
import co.fumigaplagas.billing.application.port.out.Ports.InvoiceRepository;
import co.fumigaplagas.billing.application.port.out.Ports.Method;
import co.fumigaplagas.billing.application.port.out.Ports.Payment;
import co.fumigaplagas.billing.domain.BillingException;
import co.fumigaplagas.billing.domain.model.Invoice;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class BillingTest {
    static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    static final UUID EMPRESA = UUID.randomUUID(), COLEGIO = UUID.randomUUID(), VIEJO = UUID.randomUUID();

    final Map<UUID, Invoice> stored = new HashMap<>();
    final List<Payment> payments = new ArrayList<>();
    final List<String> events = new ArrayList<>();
    long seq = 0;
    Clock clock = Clock.fixed(Instant.parse("2026-11-29T15:00:00Z"), BOGOTA);

    final InvoiceRepository repo = new InvoiceRepository() {
        public void insert(Invoice i) { stored.put(i.id(), i); }
        public void updateStatus(Invoice i) { stored.put(i.id(), i); }
        public Optional<Invoice> findById(UUID id) { return Optional.ofNullable(stored.get(id)); }
        public boolean exists(UUID c, LocalDate p) { return stored.values().stream().anyMatch(i -> i.customerId().equals(c) && i.period().equals(p)); }
        public List<Invoice> search(LocalDate p, UUID c) {
            return stored.values().stream().filter(i -> (p == null || i.period().equals(p)) && (c == null || i.customerId().equals(c))).toList();
        }
        public long nextSequence() { return ++seq; }
        public void addPayment(Payment p) { payments.add(p); }
        public List<Payment> payments(UUID id) { return payments.stream().filter(p -> p.invoiceId().equals(id)).toList(); }
        public Map<UUID, Long> paidByInvoice(Collection<UUID> ids) {
            return payments.stream().filter(p -> ids.contains(p.invoiceId()))
                    .collect(Collectors.groupingBy(Payment::invoiceId, Collectors.summingLong(Payment::amountCop)));
        }
    };

    Billing billing() {
        return new Billing(repo, () -> List.of(
                new ContractInfo(EMPRESA, "Empresa Ejemplo S.A.", "900.123.456-7", "Premium Industrial", 6_800_000, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
                new ContractInfo(COLEGIO, "Colegio San Martin", "800.456.789-2", "Institucional", 1_200_000, LocalDate.of(2026, 3, 1), LocalDate.of(2027, 2, 28)),
                new ContractInfo(VIEJO, "Cliente Viejo", "1", "Comercial", 900_000, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 6, 30))),
                (type, data) -> events.add(type), clock);
    }

    @Test
    void generaUnaFacturaPorContratoVigenteConIvaYNoDuplica() {
        var g = billing().generate(YearMonth.of(2026, 11));
        assertEquals(2, g.created().size());
        assertEquals(List.of("Cliente Viejo: contrato no vigente en 2026-11"), g.skipped());
        Invoice empresa = g.created().get(0);
        assertEquals("FAC-2026-001", empresa.number());
        assertEquals(1_292_000, empresa.taxCop());                // 19 %
        assertEquals(8_092_000, empresa.totalCop());
        assertEquals(LocalDate.of(2026, 12, 29), empresa.dueOn()); // 30 dias
        assertEquals(LocalDate.of(2026, 11, 1), empresa.period());

        var again = billing().generate(YearMonth.of(2026, 11));
        assertEquals(0, again.created().size());
        assertEquals(3, again.skipped().size());
        assertEquals("BIL_FUTURE", assertThrows(BillingException.class, () -> billing().generate(YearMonth.of(2026, 12))).code());
    }

    @Test
    void pagosParcialesHastaPagadaYVencidaDespuesDelPlazo() {
        Invoice inv = billing().generate(YearMonth.of(2026, 11)).created().get(1); // colegio: 1.428.000
        Billing b = billing();
        var partial = b.registerPayment(inv.id(), 428_000, LocalDate.of(2026, 11, 29), Method.TRANSFER, "TRX-1");
        assertEquals(Invoice.Display.PENDING, partial.display());
        assertEquals(1_000_000, partial.balanceCop());
        assertEquals("BIL_OVERPAID", assertThrows(BillingException.class,
                () -> b.registerPayment(inv.id(), 2_000_000, LocalDate.of(2026, 11, 29), Method.CASH, null)).code());
        var paid = b.registerPayment(inv.id(), 1_000_000, LocalDate.of(2026, 11, 29), Method.CASH, null);
        assertEquals(Invoice.Display.PAID, paid.display());
        assertEquals(List.of("billing.invoice.issued", "billing.invoice.issued", "billing.invoice.paid"), events);

        Invoice other = stored.values().stream().filter(i -> i.customerId().equals(EMPRESA)).findFirst().orElseThrow();
        clock = Clock.fixed(Instant.parse("2026-12-30T15:00:00Z"), BOGOTA);
        assertEquals(Invoice.Display.OVERDUE, billing().detail(other.id(), null).invoice().display());
        assertEquals(1, billing().search(null, null, Invoice.Display.OVERDUE, null).size());
    }

    @Test
    void anularSoloSinPagosYElClienteSoloVeLasSuyas() {
        var g = billing().generate(YearMonth.of(2026, 11));
        Invoice empresa = g.created().get(0);
        Billing b = billing();
        b.registerPayment(empresa.id(), 1_000, LocalDate.of(2026, 11, 29), Method.CARD, null);
        assertEquals("BIL_HAS_PAYMENTS", assertThrows(BillingException.class, () -> b.voidInvoice(empresa.id(), "error")).code());
        assertEquals(Invoice.Display.VOID, b.voidInvoice(g.created().get(1).id(), "Cuota equivocada").display());

        assertEquals(1, b.search(null, null, null, EMPRESA).size());
        assertThrows(BillingException.class, () -> b.detail(empresa.id(), COLEGIO));
    }
}
