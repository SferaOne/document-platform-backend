package io.mioasis.document.api.templates;

import io.mioasis.document.api.text.TextToolException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestControllerAdvice(assignableTypes=TemplateController.class)
public class TemplateExceptionHandler {
 @ExceptionHandler(TextToolException.class)
 public ResponseEntity<?> toolUnavailable(TextToolException e){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("code",e.code(),"message",message(e)));}
 @ExceptionHandler(IllegalArgumentException.class)
 public ResponseEntity<?> badInput(IllegalArgumentException e){return ResponseEntity.unprocessableEntity().body(Map.of("code",code(e),"message",message(e)));}
 @ExceptionHandler(IllegalStateException.class)
 public ResponseEntity<?> conflict(IllegalStateException e){return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code",code(e),"message",message(e)));}
 @ExceptionHandler(DataIntegrityViolationException.class)
 public ResponseEntity<?> duplicate(DataIntegrityViolationException e){return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code","TEMPLATE_CONSTRAINT_VIOLATION","message","Database constraint violation"));}
 private String message(Exception e){return e.getMessage()==null?"UNKNOWN":e.getMessage();}
 private String code(Exception e){String s=message(e);int colon=s.indexOf(':');return colon>0?s.substring(0,colon):s;}
}
