package co.fumigaplagas.billing.adapter.in;

import co.fumigaplagas.billing.application.port.out.Ports.Method;
import co.fumigaplagas.billing.application.usecase.Billing;
import co.fumigaplagas.billing.application.usecase.Billing.InvoiceDetail;
import co.fumigaplagas.billing.application.usecase.Billing.InvoiceView;
import co.fumigaplagas.billing.domain.BillingException;
import co.fumigaplagas.billing.domain.model.Invoice;
import co.fumigaplagas.platform.security.AuthUser;
import co.fumigaplagas.platform.web.ErrorEnvelope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HU-ADM-013. ADMIN: todo. CUSTOMER: solo lee sus facturas. */
@RestController
@RequestMapping("/api/v1")
public class BillingController {
    private final Billing billing;
    private final TransactionTemplate tx;

    public BillingController(Billing billing, TransactionTemplate tx) {
        this.billing = billing;
        this.tx = tx;
    }

    public record GenerateRequest(@NotNull YearMonth period) {}

    public record GenerateResponse(YearMonth period, int created, List<String> numbers, List<String> skipped) {}

    public record PaymentRequest(@Positive long amountCop, @NotNull LocalDate paidOn, @NotNull Method method, String reference) {}

    public record VoidRequest(@NotBlank String reason) {}

    @PostMapping("/billing/generate")
    public ResponseEntity<GenerateResponse> generate(@Valid @RequestBody GenerateRequest r) {
        var g = tx.execute(s -> billing.generate(r.period()));
        return ResponseEntity.status(HttpStatus.CREATED).body(new GenerateResponse(g.period(), g.created().size(),
                g.created().stream().map(Invoice::number).toList(), g.skipped()));
    }

    @GetMapping("/invoices")
    public List<InvoiceView> search(@AuthenticationPrincipal AuthUser user, @RequestParam(required = false) YearMonth period,
                                    @RequestParam(required = false) UUID customerId, @RequestParam(required = false) Invoice.Display status) {
        return billing.search(period, customerId, status, scope(user));
    }

    @GetMapping("/invoices/{id}")
    public InvoiceDetail detail(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        return billing.detail(id, scope(user));
    }

    @PostMapping("/invoices/{id}/payments")
    public InvoiceView pay(@PathVariable UUID id, @Valid @RequestBody PaymentRequest r) {
        return tx.execute(s -> billing.registerPayment(id, r.amountCop(), r.paidOn(), r.method(), r.reference()));
    }

    @PostMapping("/invoices/{id}/void")
    public InvoiceView voidInvoice(@PathVariable UUID id, @Valid @RequestBody VoidRequest r) {
        return tx.execute(s -> billing.voidInvoice(id, r.reason()));
    }

    private static UUID scope(AuthUser user) {
        return user != null && "CUSTOMER".equals(user.role()) ? user.customerId() : null;
    }

    @ExceptionHandler(BillingException.class)
    ResponseEntity<ErrorEnvelope> domainError(BillingException e) {
        HttpStatus status = switch (e.kind()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case INVALID -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
        return ResponseEntity.status(status).body(ErrorEnvelope.of(e.code(), e.getMessage()));
    }
}
