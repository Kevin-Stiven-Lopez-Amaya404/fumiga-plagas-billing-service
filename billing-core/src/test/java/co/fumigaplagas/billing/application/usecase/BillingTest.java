package co.fumigaplagas.billing.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.fumigaplagas.billing.application.port.out.Ports.InvoiceRepository;
import co.fumigaplagas.billing.application.port.out.Ports.Method;
import co.fumigaplagas.billing.application.port.out.Ports.Payment;
import co.fumigaplagas.billing.application.port.out.Ports.PaymentRow;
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

/** Cobro por servicio (dueño, 2026-12-13): una cuenta por orden finalizada con valor; IVA solo si el cliente lo cobra. */
class BillingTest {
    static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    static final UUID EMPRESA = UUID.randomUUID(), CASA = UUID.randomUUID();
    static final UUID OS_EMPRESA = UUID.randomUUID(), OS_CASA = UUID.randomUUID(), OS_SIN_VALOR = UUID.randomUUID();

    final Map<UUID, Invoice> stored = new HashMap<>();
    final List<Payment> payments = new ArrayList<>();
    final List<String> events = new ArrayList<>();
    final Map<UUID, Invoice.Charge> charges = new HashMap<>();
    long seq = 0;
    Clock clock = Clock.fixed(Instant.parse("2026-11-29T15:00:00Z"), BOGOTA);

    final InvoiceRepository repo = new InvoiceRepository() {
        public void insert(Invoice i) { stored.put(i.id(), i); }
        public void updateStatus(Invoice i) { stored.put(i.id(), i); }
        public Optional<Invoice> findById(UUID id) { return Optional.ofNullable(stored.get(id)); }
        public boolean existsForOrder(UUID o) { return stored.values().stream().anyMatch(i -> o.equals(i.orderId()) && i.status() != Invoice.Status.VOID); }
        public List<Invoice> byPeriod(LocalDate f, LocalDate t) {
            return stored.values().stream().filter(i -> !i.period().isBefore(f) && !i.period().isAfter(t)).toList();
        }
        public List<PaymentRow> paymentsBetween(LocalDate f, LocalDate t) {
            return payments.stream().filter(p -> !p.paidOn().isBefore(f) && !p.paidOn().isAfter(t)).map(p -> {
                Invoice i = stored.get(p.invoiceId());
                return new PaymentRow(p.paidOn(), p.amountCop(), i.customerId(), i.customerName(), i.customerKind());
            }).toList();
        }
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

    BillingTest() {
        charges.put(OS_EMPRESA, new Invoice.Charge(OS_EMPRESA, "OS-2026-140", LocalDate.of(2026, 11, 20), "Bodega 42", 1_000_000,
                EMPRESA, "Empresa Ejemplo S.A.", "900.123.456-7", "company", true));
        charges.put(OS_CASA, new Invoice.Charge(OS_CASA, "OS-2026-141", LocalDate.of(2026, 11, 28), "Casa", 180_000,
                CASA, "Pedro Perez", "1012345678", "person", false));
    }

    Billing billing() {
        return new Billing(repo, id -> Optional.ofNullable(charges.get(id)), (type, data) -> events.add(type), clock);
    }

    @Test
    void cadaServicioFinalizadoConValorSeCobraUnaVezYElIvaDependeDelCliente() {
        Invoice empresa = billing().onOrderEvent(OS_EMPRESA).orElseThrow();
        assertEquals("FAC-2026-001", empresa.number());
        assertEquals(190_000, empresa.taxCop());                   // 19 %
        assertEquals(1_190_000, empresa.totalCop());
        assertEquals(LocalDate.of(2026, 12, 29), empresa.dueOn()); // 30 dias
        assertEquals(LocalDate.of(2026, 11, 1), empresa.period());
        assertEquals("OS-2026-140", empresa.orderCode());

        Invoice casa = billing().onOrderEvent(OS_CASA).orElseThrow();
        assertEquals(0, casa.taxCop());                             // persona sin IVA
        assertEquals(180_000, casa.totalCop());

        assertTrue(billing().onOrderEvent(OS_EMPRESA).isEmpty());   // el evento llego dos veces
        assertTrue(billing().onOrderEvent(OS_SIN_VALOR).isEmpty()); // sin valor todavia: nada que cobrar
        assertEquals(2, stored.size());
        assertEquals(List.of("billing.invoice.issued", "billing.invoice.issued"), events);
    }

    @Test
    void pagosParcialesHastaPagadaYVencidaDespuesDelPlazo() {
        Invoice casa = billing().onOrderEvent(OS_CASA).orElseThrow();
        Invoice empresa = billing().onOrderEvent(OS_EMPRESA).orElseThrow();
        Billing b = billing();
        var partial = b.registerPayment(casa.id(), 80_000, LocalDate.of(2026, 11, 29), Method.TRANSFER, "TRX-1");
        assertEquals(Invoice.Display.PENDING, partial.display());
        assertEquals(100_000, partial.balanceCop());
        assertEquals("BIL_OVERPAID", assertThrows(BillingException.class,
                () -> b.registerPayment(casa.id(), 200_000, LocalDate.of(2026, 11, 29), Method.CASH, null)).code());
        assertEquals(Invoice.Display.PAID, b.registerPayment(casa.id(), 100_000, LocalDate.of(2026, 11, 29), Method.CASH, null).display());

        clock = Clock.fixed(Instant.parse("2026-12-30T15:00:00Z"), BOGOTA);
        assertEquals(Invoice.Display.OVERDUE, billing().detail(empresa.id(), null).invoice().display());
        assertEquals(1, billing().search(null, null, Invoice.Display.OVERDUE, null).size());
    }

    @Test
    void anularSoloSinPagosYElClienteSoloVeLasSuyas() {
        Invoice empresa = billing().onOrderEvent(OS_EMPRESA).orElseThrow();
        Invoice casa = billing().onOrderEvent(OS_CASA).orElseThrow();
        Billing b = billing();
        b.registerPayment(empresa.id(), 1_000, LocalDate.of(2026, 11, 29), Method.CARD, null);
        assertEquals("BIL_HAS_PAYMENTS", assertThrows(BillingException.class, () -> b.voidInvoice(empresa.id(), "error")).code());
        assertEquals(Invoice.Display.VOID, b.voidInvoice(casa.id(), "Valor equivocado").display());
        assertEquals(1, b.search(null, null, null, EMPRESA).size());
        assertThrows(BillingException.class, () -> b.detail(empresa.id(), CASA));
        assertTrue(b.onOrderEvent(OS_CASA).isPresent()); // anulada por valor equivocado: se vuelve a cobrar
    }

    @Test
    void ingresosFacturadoCobradoYPendientePorMesClienteYTipo() {
        Invoice empresa = billing().onOrderEvent(OS_EMPRESA).orElseThrow();
        Invoice casa = billing().onOrderEvent(OS_CASA).orElseThrow();
        Billing b = billing();
        b.registerPayment(casa.id(), 180_000, LocalDate.of(2026, 11, 29), Method.CASH, null);
        b.registerPayment(empresa.id(), 190_000, LocalDate.of(2026, 11, 29), Method.TRANSFER, null);

        var r = b.income(YearMonth.of(2026, 10), YearMonth.of(2026, 11));
        assertEquals(2, r.totals().services());
        assertEquals(1_370_000, r.totals().invoicedCop());
        assertEquals(370_000, r.totals().collectedCop());
        assertEquals(1_000_000, r.totals().pendingCop());
        assertEquals(List.of("2026-11"), r.byMonth().stream().map(Billing.IncomeLine::key).toList());
        assertEquals("Empresa Ejemplo S.A.", r.byCustomer().get(0).label()); // el que mas factura primero
        assertEquals(Map.of("company", 1_000_000L, "person", 0L),
                r.byKind().stream().collect(Collectors.toMap(Billing.IncomeLine::key, Billing.IncomeLine::pendingCop)));

        assertEquals("BIL_RANGE", assertThrows(BillingException.class, () -> b.income(YearMonth.of(2026, 12), YearMonth.of(2026, 11))).code());
        assertEquals("BIL_RANGE", assertThrows(BillingException.class, () -> b.income(YearMonth.of(2024, 1), YearMonth.of(2026, 11))).code());
    }
}
