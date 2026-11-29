package co.fumigaplagas.billing.domain;

/** Error de negocio del dominio billing. code = codigo estable para la API (docs/07-api). */
public class BillingException extends RuntimeException {
    public enum Kind { NOT_FOUND, CONFLICT, INVALID }

    private final Kind kind;
    private final String code;

    private BillingException(Kind kind, String code, String message) {
        super(message);
        this.kind = kind;
        this.code = code;
    }

    public static BillingException notFound(String code, String message) { return new BillingException(Kind.NOT_FOUND, code, message); }
    public static BillingException conflict(String code, String message) { return new BillingException(Kind.CONFLICT, code, message); }
    public static BillingException invalid(String code, String message) { return new BillingException(Kind.INVALID, code, message); }

    public Kind kind() { return kind; }
    public String code() { return code; }
}
