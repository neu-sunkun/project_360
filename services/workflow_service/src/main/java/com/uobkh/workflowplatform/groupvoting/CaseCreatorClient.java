package com.uobkh.workflowplatform.groupvoting;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Resolve the original creator through the owning service, never from workflow variables. */
@Component
public class CaseCreatorClient {
    private final RestClient client;
    @org.springframework.beans.factory.annotation.Value("${execution-recovery.case-key-file:}")private String caseKeyFile = "";
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.uobkh.workflowplatform.access.ServiceJwt serviceJwt;
    private final String baseUrl;
    public CaseCreatorClient(@Value("${case-api.base-url}") String baseUrl) {
        this.baseUrl=baseUrl;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
    @jakarta.annotation.PostConstruct void validateTransport(){
        if(jwt())serviceJwt.validatePeerTarget(java.net.URI.create(baseUrl));
        else {
            try { caseKey(); }
            catch (IllegalStateException missing) {
                throw new IllegalStateException(
                        "Case service credential is required when service JWT mode is disabled: configure execution-recovery.case-key-file with a valid key (at least 32 characters)");
            }
        }
    }
    public String creator(String reference, String businessKey) {
        return owner(reference,businessKey,null,null).createdBy();
    }

    public Owner owner(String reference, String businessKey, String viewer, String process) {
        if (reference == null || !reference.matches("[1-9][0-9]{0,18}")) throw new IllegalArgumentException("Missing case reference");
        var request=client.get().uri(builder -> {
            builder.path("/api/v1/internal/cases/{id}");
            if (viewer != null) builder.queryParam("viewer",viewer);
            if (process != null) builder.queryParam("process",process);
            return builder.build(reference);
        });
        authenticate(request);
        var owner = request.retrieve().body(Owner.class);
        if (owner == null) throw new IllegalStateException("Case identity response is unavailable");
        if (!java.util.Objects.equals(businessKey, owner.caseNumber())) throw new CaseIdentityMismatch();
        if (owner.createdBy() == null || owner.createdBy().isBlank() || owner.createdBy().length() > 120)
            throw new UntrustedCreator();
        return owner;
    }

    private void authenticate(RestClient.RequestHeadersSpec<?> request) {
        if(jwt()) {
            try {
                serviceJwt.validatePeerTarget(java.net.URI.create(baseUrl));
                request.header(com.uobkh.workflowplatform.access.ServiceJwt.HEADER,serviceJwt.authorization("case-api","case.creator.read"));
            } catch (RuntimeException unavailable) {
                throw new IllegalStateException("Internal case identity trust unavailable");
            }
        } else {
            request.header("X-Case-Service-Key", caseKey());
        }
    }

    private boolean jwt() {
        return serviceJwt != null && serviceJwt.enabled();
    }

    private String caseKey() {
        if (caseKeyFile == null || caseKeyFile.isBlank()) {
            throw new IllegalStateException("Internal case identity trust unavailable");
        }
        try {
            String key = java.nio.file.Files.readString(java.nio.file.Path.of(caseKeyFile)).trim();
            if (key.length() < 32) throw new IllegalStateException();
            return key;
        } catch (Exception failure) {
            throw new IllegalStateException("Internal case identity trust unavailable");
        }
    }

    public ExternalOrigin origin(String reference, String businessKey) {
        if (reference == null || !reference.matches("[1-9][0-9]{0,18}")) {
            throw new IllegalArgumentException("Missing case reference");
        }
        var request = client.get().uri("/api/v1/internal/cases/{id}/origin", reference);
        authenticate(request);
        var origin = request.retrieve().body(ExternalOrigin.class);
        if (origin == null || (businessKey != null && !businessKey.isBlank() && !businessKey.equals(origin.caseNumber()))) {
            throw new IllegalArgumentException("Case origin could not be verified");
        }
        return origin;
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record ExternalOrigin(String caseNumber, String source, String reference) { }

    public static final class UntrustedCreator extends IllegalArgumentException {
        public UntrustedCreator() { super("Case creator is not a trusted person or service"); }
    }

    public static final class CaseIdentityMismatch extends IllegalArgumentException {
        public CaseIdentityMismatch() { super("Case creator could not be verified"); }
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record Owner(String caseNumber, String createdBy, Boolean participantView, Boolean boundWorkflow,
                        Boolean currentWorkflow, String requestTypeCode) {
        public Owner(String caseNumber, String createdBy, Boolean participantView, Boolean boundWorkflow, Boolean currentWorkflow) {
            this(caseNumber,createdBy,participantView,boundWorkflow,currentWorkflow,null);
        }
    }
}
