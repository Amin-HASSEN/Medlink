package fr.medilink.core;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail status(ResponseStatusException ex) {
        ProblemDetail error = ProblemDetail.forStatusAndDetail(ex.getStatusCode(), ex.getReason());
        error.setProperty("correlationId", WebSupport.correlation());
        return error;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integrity() {
        return status(new ResponseStatusException(HttpStatus.CONFLICT, "Conflit avec une donnée existante."));
    }

    @ExceptionHandler({org.springframework.web.bind.MethodArgumentNotValidException.class,
            org.springframework.web.method.annotation.HandlerMethodValidationException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    ProblemDetail validation() {
        return status(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vérifiez les champs transmis."));
    }
}
