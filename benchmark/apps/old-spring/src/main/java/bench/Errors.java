package bench;

import org.springframework.http.*;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@ControllerAdvice
public class Errors extends ResponseEntityExceptionHandler {
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
            HttpHeaders headers, HttpStatus status, WebRequest request) {
        return new ResponseEntity<>(e.getBindingResult().getErrorCount(), headers, status);
    }

    @Override
    protected ResponseEntity<Object> handleBindException(BindException e, HttpHeaders headers, HttpStatus status,
            WebRequest request) {
        return new ResponseEntity<>(headers, status);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<String> failed(ResponseStatusException e) {
        HttpStatus status = e.getStatus();
        return ResponseEntity.status(status).body(e.getReason());
    }

    @ExceptionHandler(HttpStatusCodeException.class)
    ResponseEntity<String> remote(HttpStatusCodeException e) {
        HttpStatus status = e.getStatusCode();
        return new ResponseEntity<>(e.getResponseBodyAsString(), status);
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<String> state(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
    }
}
