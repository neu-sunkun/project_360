package com.uobkh.pif.manual;

import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@ConditionalOnProperty(name = "pif.manual.enabled", havingValue = "true")
public class ManualController {
    private final ManualFlow flow;

    public ManualController(ManualFlow flow) { this.flow = flow; }

    @GetMapping("/")
    ResponseEntity<Resource> page() { return asset("index.html", MediaType.TEXT_HTML); }

    @GetMapping("/manual.js")
    ResponseEntity<Resource> script() { return asset("manual.js", MediaType.valueOf("text/javascript")); }

    @GetMapping("/manual.css")
    ResponseEntity<Resource> style() { return asset("manual.css", MediaType.valueOf("text/css")); }

    @GetMapping("/manual/api/config")
    Object config() { return flow.config(); }

    @PostMapping(value = "/manual/api/extract", consumes = MediaType.APPLICATION_JSON_VALUE)
    Object extract(@Valid @RequestBody ManualFlow.ExtractRequest request) { return flow.extract(request); }

    @PostMapping(value = "/manual/api/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    Object review(@Valid @RequestBody ManualFlow.ReviewRequest request) { return flow.review(request); }

    @PostMapping(value = "/manual/api/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    Object preview(@Valid @RequestBody ManualFlow.ReviewRequest request) { return flow.preview(request); }

    @PostMapping(value = "/manual/api/capture", consumes = MediaType.APPLICATION_JSON_VALUE)
    Object capture(@Valid @RequestBody ManualFlow.CaptureRequest request) { return flow.capture(request); }

    @PostMapping(value = "/manual/api/return", consumes = MediaType.APPLICATION_JSON_VALUE)
    Object returnOrder(@Valid @RequestBody ManualFlow.ReturnRequest request) { return flow.returnOrder(request); }

    @ExceptionHandler(com.uobkh.pif.common.ApiException.class)
    ResponseEntity<?> api(com.uobkh.pif.common.ApiException exception) {
        return ResponseEntity.status(exception.status()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", exception.code(), "message", exception.getMessage(), "details", exception.details()));
    }

    @ExceptionHandler({org.springframework.web.bind.MethodArgumentNotValidException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class})
    ResponseEntity<?> invalid() {
        return ResponseEntity.badRequest().body(Map.of("message", "Complete the required inputs and check their size."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> failed() {
        // Pasted email content and model responses must not reach an exception log or error response.
        return ResponseEntity.internalServerError().body(Map.of("message",
                "The test could not be completed. Check the draft inputs or start a new test."));
    }

    private static ResponseEntity<Resource> asset(String name, MediaType type) {
        return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .header("Referrer-Policy", "no-referrer")
                .header("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self'; "
                        + "connect-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")
                .body(new ClassPathResource("manual-ui/" + name));
    }
}
