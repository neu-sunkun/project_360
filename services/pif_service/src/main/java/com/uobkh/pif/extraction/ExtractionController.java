package com.uobkh.pif.extraction;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

/** Synchronous, Bedrock-only extraction API behind the service's existing gateway boundary. No persistence or dispatch. */
@RestController
@RequestMapping("/api/v1/extractions")
public class ExtractionController {
    private final JsonMapper json;
    private final BedrockProperties properties;

    public ExtractionController(JsonMapper json, BedrockProperties properties) {
        this.json = json;
        this.properties = properties;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ExtractionResponse> extract(@Valid @RequestBody ExtractionRequest request) {
        long start = System.nanoTime();
        var result = new BedrockOrderExtractor(json, properties)
                .extract(request.subject() == null ? "" : request.subject(), request.body());
        var response = new ExtractionResponse("BEDROCK", properties.model(), properties.region(), result.extraction(),
                result.allocations(), result.evidence(), result.warnings(),
                new Usage(result.inputTokens(), result.outputTokens()), (System.nanoTime() - start) / 1_000_000);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }

    public record ExtractionRequest(@Size(max = 1000) String subject, @NotBlank @Size(max = 100000) String body) { }
    public record Usage(int inputTokens, int outputTokens) { }
    public record ExtractionResponse(String provider, String model, String region, OrderExtractor.Extraction extraction,
                                     List<BedrockOrderExtractor.Allocation> clientAllocations, Map<String, String> evidence,
                                     List<String> warnings, Usage usage, long elapsedMs) { }
}
