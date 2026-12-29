package edu.netwatch.exception;

import jakarta.servlet.http.*;
import java.time.Instant;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class Errors extends ResponseEntityExceptionHandler {
    public record Body(int status, String error, String message, String path, Instant timestamp) {
        public Body(HttpStatus code, String message, HttpServletRequest request) {
            this(code.value(), code.getReasonPhrase(), message, request.getRequestURI(), Instant.now());
        }
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        var code = HttpStatus.valueOf(status.value());
        String message = ex instanceof ResponseStatusException e ? e.getReason() : code.getReasonPhrase();
        if (ex instanceof org.springframework.web.bind.MethodArgumentNotValidException e && e.getFieldError() != null) {
            var field = e.getFieldError();
            message = field.getField() + " " + field.getDefaultMessage();
        }
        return new ResponseEntity<>(new Body(code, message, ((ServletWebRequest) request).getRequest()), headers, code);
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    ResponseEntity<Body> conflict(Exception ex, HttpServletRequest request) {
        return ResponseEntity.status(409).body(new Body(HttpStatus.CONFLICT, "Duplicate or concurrent change", request));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Body> unexpected(Exception ex, HttpServletRequest request) {
        logger.error("Request failed on " + request.getRequestURI(), ex);
        return ResponseEntity.internalServerError().body(
                new Body(HttpStatus.INTERNAL_SERVER_ERROR, "Request failed", request));
    }
}
