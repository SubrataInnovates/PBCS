
package com.pbcs.cardservice.exception;

import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler
        extends ResponseEntityExceptionHandler {

    // Handle custom business exceptions
    @ExceptionHandler(BusinessException.class)
    public ProblemDetail handleBusinessException(
            BusinessException ex) {

        ErrorCode errorCode = ex.getErrorCode();

        log.debug(
            "Business operation rejected: code={}",
            errorCode.name()
        );

        return createProblem(errorCode);
    }

    // Handle optimistic locking conflicts
    @ExceptionHandler(
        ObjectOptimisticLockingFailureException.class
    )
    public ProblemDetail handleOptimisticLocking(
            ObjectOptimisticLockingFailureException ex) {

        log.warn("Concurrent card update detected");

        return createProblem(ErrorCode.CONCURRENT_UPDATE);
    }

    // Handle DTO validation errors
    @Override
    protected ResponseEntity<Object>
            handleMethodArgumentNotValid(
                MethodArgumentNotValidException ex,
                HttpHeaders headers,
                HttpStatusCode status,
                WebRequest request) {

        List<FieldViolation> errors = ex
                .getBindingResult()
                .getFieldErrors()
                .stream()
                .map(error -> new FieldViolation(
                    error.getField(),
                    error.getDefaultMessage()
                ))
                .toList();

        ProblemDetail problem =
                createProblem(ErrorCode.VALIDATION_FAILED);

        problem.setProperty("errors", errors);

        return handleExceptionInternal(
                ex,
                problem,
                headers,
                status,
                request
        );
    }

    // Handle malformed JSON requests
    @Override
    protected ResponseEntity<Object>
            handleHttpMessageNotReadable(
                HttpMessageNotReadableException ex,
                HttpHeaders headers,
                HttpStatusCode status,
                WebRequest request) {

        ProblemDetail problem =
                createProblem(ErrorCode.MALFORMED_REQUEST);

        return handleExceptionInternal(
                ex,
                problem,
                headers,
                status,
                request
        );
    }

    // Common error response builder
    private ProblemDetail createProblem(ErrorCode errorCode) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                    errorCode.getStatus(),
                    errorCode.getMessage()
                );

        problem.setProperty(
            "code",
            errorCode.name()
        );

        return problem;
    }

    // Validation error response
    public record FieldViolation(
        String field,
        String message
    ) {}
}

