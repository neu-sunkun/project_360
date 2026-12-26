package com.uobkh.pif.portal;

import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.order.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
public class PortalController {
    private static final Set<String> BUSINESS_STATUSES=Set.of(
            "AWAITING_REVIEW","AWAITING_ACCEPTANCE","RETURNED_FOR_CORRECTION","COMPLETED");
    private final PortalAuthentication auth;
    private final PortalService service;
    public PortalController(PortalAuthentication auth,PortalService service) { this.auth=auth;this.service=service; }
    @GetMapping("/api/portal/{portal}/session")
    public Object session(@PathVariable String portal,HttpServletRequest r,HttpServletResponse s) {
        var actor=auth.identity(portal,r,s);var scope=service.membership(actor,portal);
        return Map.of("authenticated",true,"authorized",scope.isPresent(),"name",actor.name(),
                "scope",scope.orElse(""),"portal",portal,"workflowCommandsEnabled",service.workflowCommandsEnabled());
    }
    @GetMapping("/api/portal/tr/orders")
    public Object orders(@RequestParam(defaultValue="") String status,
            @RequestParam(defaultValue="0") @Min(0) @Max(1000000) int page,
            @RequestParam(defaultValue="25") @Min(1) @Max(25) int size,HttpServletRequest r,HttpServletResponse s) {
        if(!status.isEmpty() && !BUSINESS_STATUSES.contains(status))
            try { PifOrder.Status.valueOf(status); }
            catch(IllegalArgumentException e) { throw PortalAuthentication.failure(400,"INVALID_STATUS"); }
        return service.list(auth.identity("tr",r,s),status,page,size);
    }
    @GetMapping("/api/portal/tr/orders/{id}")
    public Object detail(@PathVariable UUID id,HttpServletRequest r,HttpServletResponse s) { return service.detail(auth.identity("tr",r,s),id); }
    @PutMapping("/api/portal/tr/orders/{id}/fields")
    public Object edit(@PathVariable UUID id,@Valid @RequestBody OrderDtos.EditFieldsRequest body,HttpServletRequest r,HttpServletResponse s) {
        return service.edit(auth.identity("tr",r,s),id,body,GatewayAuthentication.forwardedUserProof(r));
    }
    @PostMapping("/api/portal/tr/orders/{id}/preview")
    public Object preview(@PathVariable UUID id,HttpServletRequest r,HttpServletResponse s) { return service.preview(auth.identity("tr",r,s),id); }
    @PostMapping("/api/portal/tr/orders/{id}/submit")
    public Object submit(@PathVariable UUID id,@Valid @RequestBody OrderDtos.SubmitRequest body,HttpServletRequest r,HttpServletResponse s) {
        return service.submit(auth.identity("tr",r,s),id,body,GatewayAuthentication.forwardedUserProof(r));
    }
    @GetMapping("/api/portal/eam/notices")
    public Object notices(@RequestParam(defaultValue="false") boolean accepted,
            @RequestParam(defaultValue="0") @Min(0) @Max(1000000) int page,
            @RequestParam(defaultValue="25") @Min(1) @Max(25) int size,HttpServletRequest r,HttpServletResponse s) {
        return service.notices(auth.identity("eam",r,s),accepted,page,size);
    }
    public record Acceptance(@NotNull @Min(1) Integer version) { }
    @PostMapping("/api/portal/eam/notices/{id}/accept")
    public Object accept(@PathVariable UUID id,@Valid @RequestBody Acceptance body,HttpServletRequest r,HttpServletResponse s) {
        service.accept(auth.identity("eam",r,s),id,body.version());return Map.of("accepted",true);
    }
}
