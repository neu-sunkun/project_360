package com.workbench.entra;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class Errors {
  @ExceptionHandler(Settings.Failure.class) public ResponseEntity<?> known(Settings.Failure failure){return ResponseEntity.status(failure.status).body(Map.of("error",failure.code));}
  @ExceptionHandler(Exception.class) public ResponseEntity<?> unavailable(Exception failure){return ResponseEntity.status(503).body(Map.of("error","ENTRA_SERVICE_UNAVAILABLE"));}
}
