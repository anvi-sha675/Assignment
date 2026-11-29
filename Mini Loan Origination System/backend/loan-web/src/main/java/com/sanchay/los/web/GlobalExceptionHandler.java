package com.sanchay.los.web;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.sanchay.los.model.exception.AuthenticationException;
import com.sanchay.los.model.exception.AuthorizationException;
import com.sanchay.los.model.exception.BusinessRuleException;
import com.sanchay.los.model.exception.ConcurrencyException;
import com.sanchay.los.model.exception.DataAccessException;
import com.sanchay.los.model.exception.DuplicateResourceException;
import com.sanchay.los.model.exception.FaultInjectedException;
import com.sanchay.los.model.exception.InvalidStateTransitionException;
import com.sanchay.los.model.exception.LosException;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.web.security.TraceIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Maps every error to RFC 7807 application/problem+json with: type, title, status, detail,
 * code, errors[] (field-level), details (e.g. the duplicate-mobile card) and traceId.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail, List<Map<String, String>> errors,
                                                  Map<String, Object> details, HttpServletRequest req) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(status.getReasonPhrase());
        pd.setType(URI.create("https://sanchay-los/errors/" + code.toLowerCase().replace('_', '-')));
        pd.setInstance(URI.create(req.getRequestURI()));
        pd.setProperty("code", code);
        pd.setProperty("traceId", req.getAttribute(TraceIdFilter.ATTRIBUTE));
        if (errors != null && !errors.isEmpty()) {
            pd.setProperty("errors", errors);
        }
        if (details != null && !details.isEmpty()) {
            pd.setProperty("details", details);
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(pd);
    }

    private static List<Map<String, String>> fieldErrors(Map<String, String> m) {
        return m.entrySet().stream().map(e -> Map.of("field", e.getKey(), "message", e.getValue())).collect(Collectors.toList());
    }

    @ExceptionHandler(ValidationException.class)
    ResponseEntity<ProblemDetail> validation(ValidationException e, HttpServletRequest req) {
        return problem(HttpStatus.BAD_REQUEST, e.code(), e.getMessage(), fieldErrors(e.fieldErrors()), e.details(), req);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> beanValidation(MethodArgumentNotValidException e, HttpServletRequest req) {
        Map<String, String> m = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(f -> m.putIfAbsent(f.getField(), f.getDefaultMessage()));
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Please correct the highlighted fields", fieldErrors(m), null, req);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e, HttpServletRequest req) {
        Throwable cause = e.getCause();
        if (cause instanceof MismatchedInputException mie && !mie.getPath().isEmpty()) {
            String field = mie.getPath().stream().map(JsonMappingException.Reference::getFieldName)
                    .filter(f -> f != null).collect(Collectors.joining("."));
            String expected = mie.getTargetType() == null ? "a valid value" : switch (mie.getTargetType().getSimpleName()) {
                case "Integer", "int", "Long", "long" -> "a whole number";
                case "BigDecimal" -> "an amount like 100000.00";
                case "LocalDate" -> "a date in yyyy-MM-dd format";
                default -> mie instanceof InvalidFormatException ife && ife.getTargetType().isEnum()
                        ? "one of " + java.util.Arrays.toString(ife.getTargetType().getEnumConstants()) : "a valid value";
            };
            return problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Field '" + field + "' must be " + expected,
                    fieldErrors(Map.of(field, "Must be " + expected)), null, req);
        }
        return problem(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "The request body could not be read", null, null, req);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class})
    ResponseEntity<ProblemDetail> badParam(Exception e, HttpServletRequest req) {
        return problem(HttpStatus.BAD_REQUEST, "BAD_PARAMETER", e.getMessage(), null, null, req);
    }

    @ExceptionHandler(InvalidStateTransitionException.class)
    ResponseEntity<ProblemDetail> transition(InvalidStateTransitionException e, HttpServletRequest req) {
        return problem(HttpStatus.CONFLICT, e.code(), e.getMessage(), null, e.details(), req);
    }

    @ExceptionHandler({DuplicateResourceException.class, ConcurrencyException.class})
    ResponseEntity<ProblemDetail> conflict(LosException e, HttpServletRequest req) {
        return problem(HttpStatus.CONFLICT, e.code(), e.getMessage(), null, e.details(), req);
    }

    @ExceptionHandler(BusinessRuleException.class)
    ResponseEntity<ProblemDetail> rule(BusinessRuleException e, HttpServletRequest req) {
        HttpStatus status = e.code().equals("CREDIT_ALREADY_APPROVED") ? HttpStatus.CONFLICT : HttpStatus.UNPROCESSABLE_ENTITY;
        return problem(status, e.code(), e.getMessage(), null, e.details(), req);
    }

    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(NotFoundException e, HttpServletRequest req) {
        return problem(HttpStatus.NOT_FOUND, e.code(), e.getMessage(), null, null, req);
    }

    @ExceptionHandler(AuthorizationException.class)
    ResponseEntity<ProblemDetail> forbidden(AuthorizationException e, HttpServletRequest req) {
        return problem(HttpStatus.FORBIDDEN, e.code(), e.getMessage(), null, null, req);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ProblemDetail> accessDenied(AccessDeniedException e, HttpServletRequest req) {
        return problem(HttpStatus.FORBIDDEN, "FORBIDDEN_ROLE", "Your role does not allow this action", null, null, req);
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ProblemDetail> unauthenticated(AuthenticationException e, HttpServletRequest req) {
        return problem(HttpStatus.UNAUTHORIZED, e.code(), e.getMessage(), null, null, req);
    }

    @ExceptionHandler(FaultInjectedException.class)
    ResponseEntity<ProblemDetail> fault(FaultInjectedException e, HttpServletRequest req) {
        log.warn("Demo fault injected: {}", e.getMessage());
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, e.code(), e.getMessage(), null, null, req);
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ProblemDetail> data(DataAccessException e, HttpServletRequest req) {
        log.error("Database error [{}]", req.getAttribute(TraceIdFilter.ATTRIBUTE), e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, e.code(),
                "A database error occurred. Nothing was saved. Quote the trace id to support.", null, null, req);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ProblemDetail> method(HttpRequestMethodNotSupportedException e, HttpServletRequest req) {
        return problem(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", e.getMessage(), null, null, req);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ProblemDetail> noResource(NoResourceFoundException e, HttpServletRequest req) {
        return problem(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such resource", null, null, req);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest req) {
        log.error("Unhandled error [{}]", req.getAttribute(TraceIdFilter.ATTRIBUTE), e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "Something went wrong. Quote the trace id to support.", new ArrayList<>(), null, req);
    }
}
