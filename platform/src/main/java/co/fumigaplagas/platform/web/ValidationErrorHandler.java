package co.fumigaplagas.platform.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.ErrorResponse;

/** Errores de formato de entrada comunes a todos los modulos. Los errores de negocio los traduce cada modulo. */
@RestControllerAdvice
public class ValidationErrorHandler {
    private static final Logger log = LoggerFactory.getLogger(ValidationErrorHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorEnvelope> invalid(MethodArgumentNotValidException e) {
        var details = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage()).toList();
        return ResponseEntity.badRequest().body(new ErrorEnvelope("VALIDATION_ERROR", "Datos de entrada invalidos", details));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorEnvelope> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(ErrorEnvelope.of("VALIDATION_ERROR", "Cuerpo de la solicitud invalido"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorEnvelope> badParam(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest().body(ErrorEnvelope.of("VALIDATION_ERROR", "Parametro invalido: " + e.getName()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorEnvelope> conflict(DataIntegrityViolationException e) {
        // Ultima linea de defensa (restricciones UNIQUE/CHECK de la BD); las reglas se validan antes en el dominio.
        log.warn("Violacion de integridad", e);
        return ResponseEntity.status(409).body(ErrorEnvelope.of("DATA_CONFLICT", "El dato entra en conflicto con uno existente"));
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ErrorEnvelope> forbidden(AccessDeniedException e) {
        return ResponseEntity.status(403).body(ErrorEnvelope.of("FORBIDDEN", "No tienes permiso para esta accion"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorEnvelope> tooLarge(MaxUploadSizeExceededException e) {
        return ResponseEntity.status(413).body(ErrorEnvelope.of("FILE_TOO_LARGE", "El archivo supera el tamano permitido"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorEnvelope> unexpected(Exception e) {
        // Errores HTTP de Spring (405 metodo, 404 ruta inexistente, 415 tipo...) traen su propio estado: no son 500.
        if (e instanceof ErrorResponse http) {
            int status = http.getStatusCode().value();
            ErrorEnvelope body = switch (status) {
                case 404 -> ErrorEnvelope.of("NOT_FOUND", "La ruta no existe");
                case 405 -> ErrorEnvelope.of("METHOD_NOT_ALLOWED", "Metodo no permitido para esta ruta");
                default -> ErrorEnvelope.of("BAD_REQUEST", "Solicitud no valida");
            };
            return ResponseEntity.status(status).body(body);
        }
        log.error("Error no controlado", e);
        return ResponseEntity.internalServerError().body(ErrorEnvelope.of("INTERNAL_ERROR", "Error interno, intenta de nuevo"));
    }
}
