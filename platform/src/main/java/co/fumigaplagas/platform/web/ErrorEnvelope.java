package co.fumigaplagas.platform.web;

import java.util.List;

/** Sobre de error comun a toda la API: { code, message, details[] } (docs/07-api). */
public record ErrorEnvelope(String code, String message, List<String> details) {
    public static ErrorEnvelope of(String code, String message) {
        return new ErrorEnvelope(code, message, List.of());
    }
}
