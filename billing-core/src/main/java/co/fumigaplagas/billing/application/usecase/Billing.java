package co.fumigaplagas.billing.application.usecase;

import co.fumigaplagas.billing.application.port.out.Ports.ContractInfo;
import co.fumigaplagas.billing.application.port.out.Ports.ContractsSource;
import co.fumigaplagas.billing.application.port.out.Ports.EventPublisher;
import co.fumigaplagas.billing.application.port.out.Ports.InvoiceRepository;
import co.fumigaplagas.billing.application.port.out.Ports.Method;
import co.fumigaplagas.billing.application.port.out.Ports.Payment;
import co.fumigaplagas.billing.domain.BillingException;
import co.fumigaplagas.billing.domain.model.Invoice;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** HU-ADM-013: generar las facturas del mes y registrar pagos (RN-BIL-01, RN-BIL-02). */
public class Billing {
    private final InvoiceRepository invoices;
    private final ContractsSource contracts;
    private final EventPublisher events;
    private final Clock clock;

    public Billing(InvoiceRepository invoices, ContractsSource contracts, EventPublisher events, Clock clock) {
        this.invoices = invoices;
        this.contracts = contracts;
        this.events = events;
        this.clock = clock;
    }

    public record Generated(YearMonth period, List<Invoice> created, List<String> skipped) {}

    public record InvoiceView(Invoice invoice, long paidCop, long balanceCop, Invoice.Display display) {}

    public record InvoiceDetail(InvoiceView invoice, List<Payment> payments) {}

    /** RN-BIL-01: una por cliente con contrato vigente en el mes. Repetir la generacion no duplica. */
    public Generated generate(YearMonth period) {
        if (period == null) throw BillingException.invalid("BIL_PERIOD", "Indica el mes a facturar");
        if (period.isAfter(YearMonth.now(clock))) throw BillingException.invalid("BIL_FUTURE", "No se factura un mes que no ha empezado");
        LocalDate first = period.atDay(1), last = period.atEndOfMonth(), today = LocalDate.now(clock);
        List<Invoice> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (ContractInfo c : contracts.activeContracts()) {
            if (c.startsOn().isAfter(last) || c.endsOn().isBefore(first)) {
                skipped.add(c.customerName() + ": contrato no vigente en " + period);
            } else if (invoices.exists(c.customerId(), first)) {
                skipped.add(c.customerName() + ": ya tiene factura de " + period);
            } else if (c.monthlyFeeCop() <= 0) {
                skipped.add(c.customerName() + ": el contrato no tiene cuota mensual");
            } else {
                Invoice inv = Invoice.issue(c.customerId(), c.customerName(), c.nit(), c.planName(), c.monthlyFeeCop(), period, today,
                        invoices.nextSequence(), clock.instant());
                invoices.insert(inv);
                events.publish("billing.invoice.issued", Map.of("invoiceId", inv.id().toString(), "number", inv.number(),
                        "customerId", inv.customerId().toString(), "totalCop", inv.totalCop(), "dueOn", inv.dueOn().toString()));
                created.add(inv);
            }
        }
        return new Generated(period, created, skipped);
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
