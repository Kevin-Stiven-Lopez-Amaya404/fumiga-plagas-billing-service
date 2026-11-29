package co.fumigaplagas.billing.adapter.out;

import co.fumigaplagas.billing.application.port.out.Ports.InvoiceRepository;
import co.fumigaplagas.billing.application.port.out.Ports.Method;
import co.fumigaplagas.billing.application.port.out.Ports.Payment;
import co.fumigaplagas.billing.domain.model.Invoice;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Esquema billing (fumiga-plagas-billing-db). */
public class JdbcInvoiceRepository implements InvoiceRepository {
    private static final String COLUMNS = "id, number, customer_id, customer_name, customer_nit, plan_name, period, issued_on, due_on, "
            + "subtotal_cop, tax_cop, total_cop, status, void_reason, created_at";

    private final JdbcTemplate jdbc;

    public JdbcInvoiceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Invoice i) {
        jdbc.update("INSERT INTO billing.invoice (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                i.id(), i.number(), i.customerId(), i.customerName(), i.customerNit(), i.planName(), Date.valueOf(i.period()),
                Date.valueOf(i.issuedOn()), Date.valueOf(i.dueOn()), i.subtotalCop(), i.taxCop(), i.totalCop(),
                i.status().name().toLowerCase(Locale.ROOT), i.voidReason(), Timestamp.from(i.createdAt()));
    }

    @Override
    public void updateStatus(Invoice i) {
        jdbc.update("UPDATE billing.invoice SET status = ?, void_reason = ? WHERE id = ?",
                i.status().name().toLowerCase(Locale.ROOT), i.voidReason(), i.id());
    }

    @Override
    public Optional<Invoice> findById(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM billing.invoice WHERE id = ?", (rs, n) -> map(rs), id).stream().findFirst();
    }

    @Override
    public boolean exists(UUID customerId, java.time.LocalDate period) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM billing.invoice WHERE customer_id = ? AND period = ?)",
                Boolean.class, customerId, Date.valueOf(period)));
    }

    @Override
    public List<Invoice> search(java.time.LocalDate period, UUID customerId) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (period != null) { where.append(" AND period = ?"); args.add(Date.valueOf(period)); }
        if (customerId != null) { where.append(" AND customer_id = ?"); args.add(customerId); }
        return jdbc.query("SELECT " + COLUMNS + " FROM billing.invoice" + where + " ORDER BY period DESC, number DESC LIMIT 1000",
                (rs, n) -> map(rs), args.toArray());
    }

    @Override
    public long nextSequence() {
        return jdbc.queryForObject("SELECT nextval('billing.invoice_seq')", Long.class);
    }

    @Override
    public void addPayment(Payment p) {
        jdbc.update("INSERT INTO billing.payment (id, invoice_id, amount_cop, paid_on, method, reference) VALUES (?, ?, ?, ?, ?, ?)",
                p.id(), p.invoiceId(), p.amountCop(), Date.valueOf(p.paidOn()), p.method().name().toLowerCase(Locale.ROOT), p.reference());
    }

    @Override
    public List<Payment> payments(UUID invoiceId) {
        return jdbc.query("SELECT id, invoice_id, amount_cop, paid_on, method, reference FROM billing.payment WHERE invoice_id = ? ORDER BY paid_on, created_at",
                (rs, n) -> new Payment(rs.getObject("id", UUID.class), rs.getObject("invoice_id", UUID.class), rs.getLong("amount_cop"),
                        rs.getDate("paid_on").toLocalDate(), Method.valueOf(rs.getString("method").toUpperCase(Locale.ROOT)),
                        rs.getString("reference")), invoiceId);
    }

    @Override
    public Map<UUID, Long> paidByInvoice(Collection<UUID> invoiceIds) {
        Map<UUID, Long> out = new HashMap<>();
        if (invoiceIds.isEmpty()) return out;
        jdbc.query("SELECT invoice_id, SUM(amount_cop) AS paid FROM billing.payment WHERE invoice_id = ANY (?) GROUP BY invoice_id",
                rs -> { out.put(rs.getObject("invoice_id", UUID.class), rs.getLong("paid")); },
                (Object) invoiceIds.toArray(new UUID[0]));
        return out;
    }

    private static Invoice map(ResultSet rs) throws SQLException {
        return new Invoice(rs.getObject("id", UUID.class), rs.getString("number"), rs.getObject("customer_id", UUID.class),
                rs.getString("customer_name"), rs.getString("customer_nit"), rs.getString("plan_name"),
                rs.getDate("period").toLocalDate(), rs.getDate("issued_on").toLocalDate(), rs.getDate("due_on").toLocalDate(),
                rs.getLong("subtotal_cop"), rs.getLong("tax_cop"), rs.getLong("total_cop"),
                Invoice.Status.valueOf(rs.getString("status").toUpperCase(Locale.ROOT)), rs.getString("void_reason"),
                rs.getTimestamp("created_at").toInstant());
    }
}
