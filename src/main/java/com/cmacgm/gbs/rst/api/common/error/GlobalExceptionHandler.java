package com.cmacgm.gbs.rst.api.common.error;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpServletRequest;

import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.tms.domain.TmsStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedRuntimeException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final int TRACE_LIMIT = 8_000;

    private final boolean exposeStacktrace;

    public GlobalExceptionHandler(
            @Value("${app.errors.expose-stacktrace:false}") boolean exposeStacktrace) {
        this.exposeStacktrace = exposeStacktrace;
    }

    @ExceptionHandler(ApiException.class)
    ProblemDetail handleApiException(ApiException exception, HttpServletRequest request) {
        ProblemDetail problem = problem(
                exception.status(),
                exception.code(),
                exception.status().getReasonPhrase(),
                exception.getMessage(),
                request);
        exception.properties().forEach(problem::setProperty);
        if (exception.status().is5xxServerError()) {
            log.warn("{} {} {}: {}", exception.status().value(), request.getMethod(),
                    request.getRequestURI(), exception.getMessage());
            identify(problem);
        }
        return problem;
    }

    @ExceptionHandler(TmsStateException.class)
    ProblemDetail handleTmsState(TmsStateException exception, HttpServletRequest request) {
        return problem(
                HttpStatus.CONFLICT,
                "tms-session-conflict",
                "TMS session conflict",
                exception.getMessage(),
                request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail handleValidation(
            MethodArgumentNotValidException exception,
            HttpServletRequest request) {
        Map<String, String> errors = exception.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        error -> error.getField(),
                        error -> error.getDefaultMessage() == null ? "Invalid value" : error.getDefaultMessage(),
                        (first, ignored) -> first));
        String summary = "One or more request fields are invalid.";
        String fieldDetail = errors.entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining("; "));
        ProblemDetail problem = problem(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "validation-error",
                "Validation failed",
                fieldDetail.isBlank() ? summary : summary + " " + fieldDetail,
                request);
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleDataIntegrity(
            DataIntegrityViolationException exception,
            HttpServletRequest request) {
        log.error("Data integrity {} {}", request.getMethod(), request.getRequestURI(), exception);
        return identify(problem(
                HttpStatus.CONFLICT,
                "data-conflict",
                "Data conflict",
                exposedDetail("The requested change conflicts with the current data.", exception),
                request));
    }

    /**
     * Unexpected failures on every endpoint. Dev and UAT add the stack trace.
     * Spring MVC and security errors keep the status they already have.
     */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception exception, HttpServletRequest request) throws Exception {
        if (exception instanceof ErrorResponse
                || exception instanceof AccessDeniedException
                || exception instanceof AuthenticationException) {
            throw exception;
        }
        log.error("Unhandled error {} {}", request.getMethod(), request.getRequestURI(), exception);
        String detail = exposeStacktrace
                ? exception.getClass().getSimpleName() + ": " + exception.getMessage()
                : "An unexpected error occurred.";
        ProblemDetail problem = problem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "internal-error",
                "Internal Server Error",
                detail,
                request);
        if (exposeStacktrace) {
            problem.setProperty("trace", stackTrace(exception));
        }
        return identify(problem);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail handleOptimisticLock(
            OptimisticLockingFailureException exception,
            HttpServletRequest request) {
        log.error("Optimistic lock {} {}", request.getMethod(), request.getRequestURI(), exception);
        return problem(
                HttpStatus.CONFLICT,
                "optimistic-lock-conflict",
                "Concurrent update",
                exposedDetail("The resource changed concurrently; reload it and retry.", exception),
                request);
    }

    /** Lets the user quote the number that finds this failure in the log. */
    private static ProblemDetail identify(ProblemDetail problem) {
        String requestId = RequestId.current();
        if (requestId != null) {
            problem.setProperty("requestId", requestId);
        }
        return problem;
    }

    /**
     * Dev and UAT append the underlying message. Production keeps the summary.
     */
    private String exposedDetail(String summary, Throwable exception) {
        if (!exposeStacktrace || exception == null) {
            return summary;
        }
        Throwable root = exception instanceof NestedRuntimeException nested
                ? nested.getMostSpecificCause()
                : exception;
        String message = root == null ? null : root.getMessage();
        if (message == null || message.isBlank() || message.equals(summary)) {
            return summary;
        }
        return summary + " " + message;
    }

    private static ProblemDetail problem(
            HttpStatus status,
            String code,
            String title,
            String detail,
            HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setType(URI.create("https://rst.cmacgm.com/problems/" + code));
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    private static String stackTrace(Throwable exception) {
        StringWriter writer = new StringWriter();
        exception.printStackTrace(new PrintWriter(writer));
        String text = writer.toString().trim();
        return text.length() <= TRACE_LIMIT ? text : text.substring(0, TRACE_LIMIT) + "…";
    }
}
