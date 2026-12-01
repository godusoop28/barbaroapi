package com.barbaro.api.common;

import jakarta.persistence.OptimisticLockException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * Manejo global de errores con formato Problem Details (RFC 9457).
 * Campos adicionales: {@code code} (código estable) y {@code errors} (errores por campo).
 * Nunca devuelve trazas de pila.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Mensajes amigables para restricciones conocidas de la base de datos. */
    private static final Map<String, String> CONSTRAINT_MESSAGES = Map.ofEntries(
            Map.entry("ux_users_email", "Ya existe un usuario con ese correo."),
            Map.entry("ux_roles_name", "Ya existe un rol con ese nombre."),
            Map.entry("ux_categories_code", "Ya existe una categoría con ese prefijo."),
            Map.entry("ux_categories_name", "Ya existe una categoría con ese nombre."),
            Map.entry("ux_products_base_code", "Ya existe un producto con ese código."),
            Map.entry("materials_code_key", "Ya existe un material con ese código."),
            Map.entry("material_types_code_key", "Ya existe un tipo de material con ese código."),
            Map.entry("ux_material_types_name", "Ya existe un tipo de material con ese nombre."),
            Map.entry("ux_material_grades_code", "Ya existe un rango con ese código para este tipo de material."),
            Map.entry("attributes_code_key", "Ya existe una característica con ese código."),
            Map.entry("ux_attributes_name", "Ya existe una característica con ese nombre."),
            Map.entry("ux_attribute_options_code", "Ya existe una opción con ese código en esta característica."),
            Map.entry("ux_product_sizes_code", "Ya existe un tamaño con ese código en este producto."),
            Map.entry("ux_product_attributes", "La característica ya está asignada al producto."),
            Map.entry("ux_consumptions", "Ya existe un consumo para esa característica y tamaño."),
            Map.entry("ux_variants_code", "Ese código de configuración ya existe."),
            Map.entry("ux_orders_quotation", "Esta cotización ya fue convertida en pedido."),
            Map.entry("ux_overrides_active", "Ya existe un precio especial activo para esa configuración."),
            Map.entry("customer_payments_idempotency_key_key", "Este cobro ya fue registrado."),
            Map.entry("supplier_payments_idempotency_key_key", "Este pago ya fue registrado."),
            Map.entry("ck_order_suppliers_amounts", "Los importes del proveedor no son válidos: el total pagado no puede superar el costo acordado.")
    );

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApi(ApiException ex) {
        ProblemDetail pd = problem(ex.getStatus(), ex.getMessage(), ex.getCode());
        if (!ex.getFieldErrors().isEmpty()) pd.setProperty("errors", ex.getFieldErrors());
        return ResponseEntity.status(ex.getStatus()).body(pd);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
        List<ApiException.FieldError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ApiException.FieldError(fe.getField(), fe.getDefaultMessage()))
                .toList();
        ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "Revisa los datos marcados.", "VALIDATION");
        pd.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(pd);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraint(ConstraintViolationException ex) {
        List<ApiException.FieldError> errors = ex.getConstraintViolations().stream()
                .map(v -> new ApiException.FieldError(v.getPropertyPath().toString(), v.getMessage())).toList();
        ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "Revisa los datos marcados.", "VALIDATION");
        pd.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(pd);
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<ProblemDetail> handleOptimistic(Exception ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem(HttpStatus.CONFLICT,
                "Otra persona modificó esta información mientras la editabas. Recarga la página para ver los cambios más recientes.",
                "CONCURRENT_MODIFICATION"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleIntegrity(DataIntegrityViolationException ex) {
        String raw = String.valueOf(ex.getMostSpecificCause().getMessage());
        for (Map.Entry<String, String> e : CONSTRAINT_MESSAGES.entrySet()) {
            if (raw.contains(e.getKey())) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(problem(HttpStatus.CONFLICT, e.getValue(), "DUPLICATE"));
            }
        }
        if (raw.contains("foreign key") || raw.contains("llave foránea")) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(problem(HttpStatus.CONFLICT,
                    "No se puede completar la operación porque hay información relacionada.", "IN_USE"));
        }
        log.warn("Violación de integridad no mapeada: {}", raw);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem(HttpStatus.CONFLICT,
                "La información no es válida o entra en conflicto con otro registro.", "INTEGRITY"));
    }

    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    public ResponseEntity<ProblemDetail> handleDenied(Exception ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(problem(HttpStatus.FORBIDDEN,
                "No tienes permiso para realizar esta acción.", "FORBIDDEN"));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, MissingServletRequestPartException.class})
    public ResponseEntity<ProblemDetail> handleBadRequest(Exception ex) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST,
                "La solicitud no tiene el formato esperado.", "BAD_REQUEST"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ProblemDetail> handleUpload(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(problem(HttpStatus.PAYLOAD_TOO_LARGE,
                "El archivo es demasiado grande.", "FILE_TOO_LARGE"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethod(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(problem(HttpStatus.METHOD_NOT_ALLOWED,
                "Operación no permitida.", "METHOD_NOT_ALLOWED"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResource(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem(HttpStatus.NOT_FOUND, "Recurso no encontrado.", "NOT_FOUND"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
        log.error("Error inesperado", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem(HttpStatus.INTERNAL_SERVER_ERROR,
                "Ocurrió un error inesperado. Intenta de nuevo; si persiste, contacta al administrador.", "INTERNAL"));
    }

    public static ProblemDetail problem(HttpStatus status, String detail, String code) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setType(URI.create("about:blank"));
        pd.setTitle(status.getReasonPhrase());
        pd.setProperty("code", code);
        return pd;
    }
}
