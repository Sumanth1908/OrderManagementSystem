package com.example.oms.exceptions;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mapping.PropertyReferenceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;

/**
 * Central mapping from exceptions to RFC 9457 {@code application/problem+json} responses.
 * Every domain exception carries the structured context (order id, statuses involved) needed
 * for its {@link ProblemDetail} — handlers here just extract and attach it, no business logic.
 * New domain exceptions should follow this same pattern rather than being handled ad hoc in a
 * controller.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** {@code 404} — no order exists with the requested id. */
    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail handleOrderNotFound(OrderNotFoundException ex) {
        log.warn("Order not found: {}", ex.getOrderId());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Order not found");
        problem.setProperty("orderId", ex.getOrderId());
        return problem;
    }

    /** {@code 409} — requested status is not reachable from the order's current status. */
    @ExceptionHandler(InvalidStatusTransitionException.class)
    public ProblemDetail handleInvalidTransition(InvalidStatusTransitionException ex) {
        log.warn("Rejected invalid transition for order {}: {} -> {}", ex.getOrderId(), ex.getCurrentStatus(),
                ex.getRequestedStatus());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Invalid status transition");
        problem.setProperty("orderId", ex.getOrderId());
        problem.setProperty("currentStatus", ex.getCurrentStatus());
        problem.setProperty("requestedStatus", ex.getRequestedStatus());
        return problem;
    }

    /** {@code 409} — order is not {@code PENDING} (includes re-cancelling an already-cancelled order). */
    @ExceptionHandler(OrderNotCancellableException.class)
    public ProblemDetail handleNotCancellable(OrderNotCancellableException ex) {
        log.warn("Rejected cancel for order {} in status {}", ex.getOrderId(), ex.getCurrentStatus());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Order cannot be cancelled");
        problem.setProperty("orderId", ex.getOrderId());
        problem.setProperty("currentStatus", ex.getCurrentStatus());
        return problem;
    }

    /** {@code 400} — bean-validation constraint violations on the request body, one entry per failed field. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of(
                        "field", fe.getField(),
                        "rejectedValue", String.valueOf(fe.getRejectedValue()),
                        "message", String.valueOf(fe.getDefaultMessage())))
                .toList();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
        problem.setTitle("Validation failed");
        problem.setProperty("errors", errors);
        return problem;
    }

    /** {@code 400} — malformed JSON or an unparseable enum value (e.g. an unknown status literal). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleNotReadable(HttpMessageNotReadableException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Malformed request body. Allowed status values: PENDING, PROCESSING, SHIPPED, DELIVERED, CANCELLED");
        problem.setTitle("Malformed request");
        return problem;
    }

    /** {@code 400} — a path/query parameter couldn't be converted to its target type (e.g. a non-UUID id). */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String detail = "Invalid value '%s' for parameter '%s'".formatted(ex.getValue(), ex.getName());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problem.setTitle("Invalid request parameter");
        return problem;
    }

    /** {@code 400} — {@code ?sort=} references a field that doesn't exist on the sorted entity. */
    @ExceptionHandler(PropertyReferenceException.class)
    public ProblemDetail handlePropertyReference(PropertyReferenceException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Invalid sort field");
        return problem;
    }

    /** {@code 400} — catch-all for domain invariant violations raised as {@link IllegalArgumentException}. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Invalid request");
        return problem;
    }

    /** {@code 500} — last-resort handler; logs the full stack trace, returns no internal detail to the client. */
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex, WebRequest request) {
        log.error("Unexpected error handling request {}", request.getDescription(false), ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred");
        problem.setTitle("Internal server error");
        return problem;
    }
}
