package co.fumigaplagas.billing.domain.model;

import co.fumigaplagas.billing.domain.BillingException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Cuenta de cobro mensual por contrato (RN-BIL-01). No es factura electronica DIAN (RN-BIL-03).
 * IVA 19 % sobre la cuota (RN-BIL-04) y 30 dias para pagar (RN-BIL-05), confirmadas por el dueno el 2026-11-29.
 */
public record Invoice(UUID id, String number, UUID customerId, String customerName, String customerNit, String planName,
                      LocalDate period, LocalDate issuedOn, LocalDate dueOn, long subtotalCop, long taxCop, long totalCop,
                      Status status, String voidReason, Instant createdAt) {

    public static final int TAX_PERCENT = 19;
    public static final int DAYS_TO_PAY = 30;

    public enum Status { ISSUED, PAID, VOID }

    /** RN-BIL-02: lo que ve el administrador. Vencida = emitida y ya paso la fecha limite. */
    public enum Display { PENDING, PAID, OVERDUE, VOID }

    public static Invoice issue(UUID customerId, String customerName, String nit, String planName, long monthlyFeeCop,
                                YearMonth period, LocalDate issuedOn, long sequence, Instant now) {
        if (monthlyFeeCop <= 0) throw BillingException.invalid("BIL_FEE", "El contrato de " + customerName + " no tiene cuota mensual");
        long tax = Math.round(monthlyFeeCop * TAX_PERCENT / 100.0);
        return new Invoice(UUID.randomUUID(), number(issuedOn.getYear(), sequence), customerId, customerName, nit, planName,
                period.atDay(1), issuedOn, issuedOn.plusDays(DAYS_TO_PAY), monthlyFeeCop, tax, monthlyFeeCop + tax,
                Status.ISSUED, null, now);
    }

    /** RN-BIL-01: FAC-AAAA-NNN (con mas de 999 al año crece a 4 cifras). */
    public static String number(int year, long sequence) {
        return "FAC-%d-%03d".formatted(year, sequence);
    }

    public Display displayOn(LocalDate today) {
        return switch (status) {
            case PAID -> Display.PAID;
            case VOID -> Display.VOID;
            case ISSUED -> today.isAfter(dueOn) ? Display.OVERDUE : Display.PENDING;
        };
    }

    /** Registra un pago (puede ser parcial). Devuelve la factura con su nuevo estado. */
    public Invoice afterPayment(long alreadyPaid, long amount) {
        if (status == Status.VOID) throw BillingException.conflict("BIL_VOID", "La factura " + number + " esta anulada");
        if (status == Status.PAID) throw BillingException.conflict("BIL_PAID", "La factura " + number + " ya esta pagada");
        if (amount <= 0) throw BillingException.invalid("BIL_AMOUNT", "El valor del pago debe ser mayor a cero");
        long balance = totalCop - alreadyPaid;
        if (amount > balance) throw BillingException.invalid("BIL_OVERPAID", "El pago supera el saldo de " + balance + " COP");
        return amount == balance ? withStatus(Status.PAID, null) : this;
    }

    public Invoice voided(String reason, long alreadyPaid) {
        if (status == Status.VOID) throw BillingException.conflict("BIL_VOID", "La factura " + number + " ya esta anulada");
        if (alreadyPaid > 0) throw BillingException.conflict("BIL_HAS_PAYMENTS", "No se puede anular: la factura " + number + " tiene pagos");
        if (reason == null || reason.isBlank()) throw BillingException.invalid("BIL_VOID_REASON", "Indica por que se anula");
        return withStatus(Status.VOID, reason.trim());
    }

    private Invoice withStatus(Status s, String reason) {
        return new Invoice(id, number, customerId, customerName, customerNit, planName, period, issuedOn, dueOn, subtotalCop, taxCop,
                totalCop, s, reason, createdAt);
    }
}
