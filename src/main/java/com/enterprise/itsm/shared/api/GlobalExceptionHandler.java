package com.enterprise.itsm.shared.api;

import com.enterprise.itsm.shared.error.ApiException;
import com.enterprise.itsm.shared.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final MessageSource messageSource;

    public GlobalExceptionHandler(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiErrorResponse> handleApiException(
            ApiException ex, HttpServletRequest request, Locale locale) {
        String detail = message(ex.detailKey(), ex.args(), locale);
        return build(ex.status(), ex.code(), List.of(new ApiError(ex.code(), ex.field(), detail)), request, locale);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest request, Locale locale) {
        List<ApiError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> new ApiError(ErrorCode.VALIDATION_FAILED, error.getField(), resolveFieldError(error, locale)))
                .toList();
        return build(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.VALIDATION_FAILED, errors, request, locale);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodValidation(
            HandlerMethodValidationException ex, HttpServletRequest request, Locale locale) {
        List<ApiError> errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> {
                    String param = result.getMethodParameter().getParameterName();
                    return result.getResolvableErrors().stream()
                            .map(err -> new ApiError(
                                    ErrorCode.VALIDATION_FAILED,
                                    param,
                                    messageSource.getMessage(err, locale)
                            ));
                })
                .toList();
        if (errors.isEmpty()) {
            errors = List.of(new ApiError(
                    ErrorCode.VALIDATION_FAILED, null, message(ErrorCode.VALIDATION_FAILED.messageKey(), locale)));
        }
        return build(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.VALIDATION_FAILED, errors, request, locale);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
            ConstraintViolationException ex, HttpServletRequest request, Locale locale) {
        List<ApiError> errors = ex.getConstraintViolations().stream()
                .map(v -> new ApiError(ErrorCode.VALIDATION_FAILED, lastPathNode(v), v.getMessage()))
                .toList();
        return build(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.VALIDATION_FAILED, errors, request, locale);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadableBody(
            HttpMessageNotReadableException ex, HttpServletRequest request, Locale locale) {
        UnrecognizedPropertyException unknown = findCause(ex, UnrecognizedPropertyException.class);
        if (unknown != null) {
            String field = unknown.getPropertyName();
            String detail = message("error.detail.unknown_property", new Object[]{field}, locale);
            return build(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.VALIDATION_FAILED,
                    List.of(new ApiError(ErrorCode.VALIDATION_FAILED, field, detail)), request, locale);
        }
        String detail = message("error.detail.malformed_json", locale);
        return build(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.VALIDATION_FAILED,
                List.of(new ApiError(ErrorCode.VALIDATION_FAILED, null, detail)), request, locale);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex, HttpServletRequest request, Locale locale) {
        String field = ex.getName();
        String detail = message("error.detail.invalid_parameter", new Object[]{field}, locale);
        return build(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.VALIDATION_FAILED,
                List.of(new ApiError(ErrorCode.VALIDATION_FAILED, field, detail)), request, locale);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParam(
            MissingServletRequestParameterException ex, HttpServletRequest request, Locale locale) {
        String field = ex.getParameterName();
        String detail = message("error.detail.missing_parameter", new Object[]{field}, locale);
        return build(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.VALIDATION_FAILED,
                List.of(new ApiError(ErrorCode.VALIDATION_FAILED, field, detail)), request, locale);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiErrorResponse> handleNotFound(
            Exception ex, HttpServletRequest request, Locale locale) {
        String detail = message("error.detail.resource_not_found", locale);
        return build(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND,
                List.of(new ApiError(ErrorCode.RESOURCE_NOT_FOUND, null, detail)), request, locale);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex, HttpServletRequest request, Locale locale) {
        String detail = message("error.detail.method_not_allowed", new Object[]{ex.getMethod()}, locale);
        return build(HttpStatus.METHOD_NOT_ALLOWED, ErrorCode.REQUEST_NOT_SUPPORTED,
                List.of(new ApiError(ErrorCode.REQUEST_NOT_SUPPORTED, null, detail)), request, locale);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException ex, HttpServletRequest request, Locale locale) {
        String detail = message("error.detail.media_type_not_supported", locale);
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCode.REQUEST_NOT_SUPPORTED,
                List.of(new ApiError(ErrorCode.REQUEST_NOT_SUPPORTED, null, detail)), request, locale);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ApiErrorResponse> handleNotAcceptable(
            HttpMediaTypeNotAcceptableException ex, HttpServletRequest request, Locale locale) {
        String detail = message("error.detail.not_acceptable", locale);
        return build(HttpStatus.NOT_ACCEPTABLE, ErrorCode.REQUEST_NOT_SUPPORTED,
                List.of(new ApiError(ErrorCode.REQUEST_NOT_SUPPORTED, null, detail)), request, locale);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(
            Exception ex, HttpServletRequest request, Locale locale) {
        String traceId = TraceIdFilter.currentTraceId(request);
        log.error("Unexpected error [traceId={}]", traceId, ex);
        String detail = message("error.detail.internal_error", locale);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR,
                List.of(new ApiError(ErrorCode.INTERNAL_ERROR, null, detail)), request, locale);
    }

    private ResponseEntity<ApiErrorResponse> build(
            HttpStatus status, ErrorCode code, List<ApiError> errors, HttpServletRequest request, Locale locale) {
        String traceId = TraceIdFilter.currentTraceId(request);
        String topMessage = message(code.messageKey(), locale);
        ApiErrorResponse body = new ApiErrorResponse(errors, topMessage, status.value(), Meta.of(traceId));
        return ResponseEntity.status(status).body(body);
    }

    private String resolveFieldError(FieldError error, Locale locale) {
        return messageSource.getMessage(error, locale);
    }

    private String message(String key, Locale locale) {
        return messageSource.getMessage(key, null, key, locale);
    }

    private String message(String key, Object[] args, Locale locale) {
        return messageSource.getMessage(key, args, key, locale);
    }

    private static String lastPathNode(ConstraintViolation<?> violation) {
        String path = violation.getPropertyPath().toString();
        int idx = path.lastIndexOf('.');
        return idx >= 0 ? path.substring(idx + 1) : path;
    }

    private static <T extends Throwable> T findCause(Throwable ex, Class<T> type) {
        Throwable current = ex;
        while (current != null) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            current = current.getCause();
        }
        return null;
    }
}
