package co.fumigaplagas.billing.application.usecase;

import co.fumigaplagas.billing.application.port.out.Ports.EventPublisher;
import co.fumigaplagas.billing.application.port.out.Ports.InvoiceRepository;
import co.fumigaplagas.billing.application.port.out.Ports.Method;
import co.fumigaplagas.billing.application.port.out.Ports.Payment;
import co.fumigaplagas.billing.application.port.out.Ports.PaymentRow;
import co.fumigaplagas.billing.application.port.out.Ports.ServiceSource;
import co.fumigaplagas.billing.domain.BillingException;
import co.fumigaplagas.billing.domain.model.Invoice;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/** HU-ADM-013: cobrar cada servicio finalizado, registrar pagos (RN-BIL-02) y trazar el dinero. */
public class Billing {
    private final InvoiceRepository invoices;
    private final ServiceSource services;
    private final EventPublisher events;
    private final Clock clock;

    public Billing(InvoiceRepository invoices, ServiceSource services, EventPublisher events, Clock clock) {
        this.invoices = invoices;
        this.services = services;
        this.events = events;
        this.clock = clock;
    }

    public record InvoiceView(Invoice invoice, long paidCop, long balanceCop, Invoice.Display display) {}

    public record InvoiceDetail(InvoiceView invoice, List<Payment> payments) {}

    /** Una fila del reporte de ingresos: key = mes (AAAA-MM), id de cliente o tipo de cliente. */
    public record IncomeLine(String key, String label, String customerKind, int services, long invoicedCop, long collectedCop, long pendingCop) {}

    public record IncomeReport(YearMonth from, YearMonth to, IncomeLine totals, List<IncomeLine> byMonth, List<IncomeLine> byCustomer,
                               List<IncomeLine> byKind) {}

    /**
     * Cobro por servicio (dueño, 2026-12-13): al finalizar una orden con valor, o al ponerle valor a una ya finalizada, se emite
     * su cuenta de cobro. Idempotente: el evento puede llegar dos veces y la orden se cobra una sola vez.
     */
    public Optional<Invoice> onOrderEvent(UUID orderId) {
        if (invoices.existsForOrder(orderId)) return Optional.empty();
        Optional<Invoice.Charge> charge = services.chargeFor(orderId).filter(c -> c.priceCop() > 0);
        if (charge.isEmpty()) return Optional.empty();
        Invoice inv = Invoice.forService(charge.get(), LocalDate.now(clock), invoices.nextSequence(), clock.instant());
        invoices.insert(inv);
        events.publish("billing.invoice.issued", Map.of("invoiceId", inv.id().toString(), "number", inv.number(),
                "customerId", inv.customerId().toString(), "orderId", orderId.toString(), "totalCop", inv.totalCop(),
                "dueOn", inv.dueOn().toString()));
        return Optional.of(inv);
    }

    /** Trazabilidad del dinero: facturado por mes del servicio, cobrado por fecha de pago, saldo de lo facturado. */
    public IncomeReport income(YearMonth from, YearMonth to) {
        if (from == null || to == null || from.isAfter(to) || from.plusMonths(24).isBefore(to)) {
            throw BillingException.invalid("BIL_RANGE", "Elige un rango de hasta 24 meses");
        }
        List<Invoice> issued = invoices.byPeriod(from.atDay(1), to.atDay(1)).stream().filter(i -> i.status() != Invoice.Status.VOID).toList();
        Map<UUID, Long> paid = invoices.paidByInvoice(issued.stream().map(Invoice::id).toList());
        List<PaymentRow> received = invoices.paymentsBetween(from.atDay(1), to.atEndOfMonth());

        Map<String, long[]> month = new TreeMap<>(), customer = new LinkedHashMap<>(), kind = new TreeMap<>();
        Map<String, String[]> customerInfo = new HashMap<>();
        for (Invoice i : issued) {
            long pending = i.totalCop() - paid.getOrDefault(i.id(), 0L);
            add(month, YearMonth.from(i.period()).toString(), 1, i.totalCop(), 0, pending);
            add(customer, i.customerId().toString(), 1, i.totalCop(), 0, pending);
            add(kind, i.customerKind(), 1, i.totalCop(), 0, pending);
            customerInfo.put(i.customerId().toString(), new String[] {i.customerName(), i.customerKind()});
        }
        for (PaymentRow p : received) {
            add(month, YearMonth.from(p.paidOn()).toString(), 0, 0, p.amountCop(), 0);
            add(customer, p.customerId().toString(), 0, 0, p.amountCop(), 0);
            add(kind, p.customerKind(), 0, 0, p.amountCop(), 0);
            customerInfo.putIfAbsent(p.customerId().toString(), new String[] {p.customerName(), p.customerKind()});
        }
        long[] total = new long[4];
        month.values().forEach(v -> { for (int k = 0; k < 4; k++) total[k] += v[k]; });
        List<IncomeLine> byCustomer = customer.entrySet().stream()
                .map(e -> line(e.getKey(), customerInfo.get(e.getKey())[0], customerInfo.get(e.getKey())[1], e.getValue()))
                .sorted(Comparator.comparingLong(IncomeLine::invoicedCop).reversed()).toList();
        return new IncomeReport(from, to, line("TOTAL", "Total", null, total),
                month.entrySet().stream().map(e -> line(e.getKey(), e.getKey(), null, e.getValue())).toList(), byCustomer,
                kind.entrySet().stream().map(e -> line(e.getKey(), e.getKey(), e.getKey(), e.getValue())).toList());
    }

    private static void add(Map<String, long[]> into, String key, long services, long invoiced, long collected, long pending) {
        long[] v = into.computeIfAbsent(key, k -> new long[4]);
        v[0] += services; v[1] += invoiced; v[2] += collected; v[3] += pending;
    }

    private static IncomeLine line(String key, String label, String kind, long[] v) {
        return new IncomeLine(key, label, kind, (int) v[0], v[1], v[2], v[3]);
    }

    /** customerScope != null: un cliente solo ve sus facturas. */
    public List<InvoiceView> search(YearMonth period, UUID customerId, Invoice.Display display, UUID customerScope) {
        List<Invoice> found = invoices.search(period == null ? null : period.atDay(1), customerScope != null ? customerScope : customerId);
        Map<UUID, Long> paid = invoices.paidByInvoice(found.stream().map(Invoice::id).toList());
        LocalDate today = LocalDate.now(clock);
        return found.stream().map(i -> view(i, paid.getOrDefault(i.id(), 0L), today))
                .filter(v -> display == null || v.display() == display).toList();
    }

    public InvoiceDetail detail(UUID id, UUID customerScope) {
        Invoice inv = get(id, customerScope);
        List<Payment> payments = invoices.payments(id);
        return new InvoiceDetail(view(inv, payments.stream().mapToLong(Payment::amountCop).sum(), LocalDate.now(clock)), payments);
    }

    public InvoiceView registerPayment(UUID invoiceId, long amountCop, LocalDate paidOn, Method method, String reference) {
        Invoice inv = get(invoiceId, null);
        if (paidOn == null || paidOn.isAfter(LocalDate.now(clock))) throw BillingException.invalid("BIL_PAID_ON", "La fecha del pago no puede ser futura");
        if (method == null) throw BillingException.invalid("BIL_METHOD", "Indica el medio de pago");
        long alreadyPaid = paidOf(invoiceId);
        Invoice after = inv.afterPayment(alreadyPaid, amountCop);
        invoices.addPayment(new Payment(UUID.randomUUID(), invoiceId, amountCop, paidOn, method, reference == null ? null : reference.trim()));
        if (after.status() != inv.status()) {
            invoices.updateStatus(after);
            events.publish("billing.invoice.paid", Map.of("invoiceId", invoiceId.toString(), "number", inv.number(),
                    "customerId", inv.customerId().toString()));
        }
        return view(after, alreadyPaid + amountCop, LocalDate.now(clock));
    }

    public InvoiceView voidInvoice(UUID invoiceId, String reason) {
        long paid = paidOf(invoiceId);
        Invoice voided = get(invoiceId, null).voided(reason, paid);
        invoices.updateStatus(voided);
        return view(voided, paid, LocalDate.now(clock));
    }

    private long paidOf(UUID invoiceId) {
        return invoices.payments(invoiceId).stream().mapToLong(Payment::amountCop).sum();
    }

    private Invoice get(UUID id, UUID customerScope) {
        return invoices.findById(id).filter(i -> customerScope == null || i.customerId().equals(customerScope))
                .orElseThrow(() -> BillingException.notFound("BIL_NOT_FOUND", "Factura no encontrada"));
    }

    private static InvoiceView view(Invoice i, long paid, LocalDate today) {
        return new InvoiceView(i, paid, i.status() == Invoice.Status.VOID ? 0 : i.totalCop() - paid, i.displayOn(today));
    }
}
