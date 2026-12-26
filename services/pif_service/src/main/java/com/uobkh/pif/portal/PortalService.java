package com.uobkh.pif.portal;

import com.uobkh.pif.common.EntraActor;
import com.uobkh.pif.order.*;
import com.uobkh.pif.sending.EmailPreviewer;
import java.time.Clock;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class PortalService {
    public record TrClient(String name,String accountNumber) { }
    public record TrSummary(UUID id,PifOrder.Status status,int version,String caseNumber,String trName,
            String trEmail,String subject,String product,java.time.Instant receivedAt,List<String> clientNames,
            long blockingChecks,String reference,String businessStatus,List<TrClient> clients) { }
    public record TrDetail(@com.fasterxml.jackson.annotation.JsonUnwrapped OrderDtos.OrderDetail order,
                           String reference,String businessStatus) { }
    public record Page<T>(List<T> items,int page,int size,long totalElements) { }
    private final PortalAccessRepository access;
    private final PortalNoticeRepository notices;
    private final OrderService service;
    private final OrderRepository orders;
    private final OrderAuditRepository audit;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Value("${pif.portal.workflow-commands-enabled:false}")
    private boolean workflowCommandsEnabled;
    public boolean workflowCommandsEnabled() { return workflowCommandsEnabled; }
    private void requireWorkflowCommands() {
        if(!workflowCommandsEnabled) throw PortalAuthentication.failure(503,"WORKFLOW_INTEGRATION_NOT_READY");
    }
    public PortalService(PortalAccessRepository access,PortalNoticeRepository notices,OrderService service,
                         OrderRepository orders,OrderAuditRepository audit,Clock clock) {
        this.access=access;this.notices=notices;this.service=service;this.orders=orders;this.audit=audit;this.clock=clock;
    }
    public Optional<String> membership(PortalAuthentication.Actor actor,String portal) {
        return access.scope(actor.tenant(),actor.object(),portal);
    }
    String scope(PortalAuthentication.Actor actor,String portal) {
        return membership(actor,portal).orElseThrow(()->PortalAuthentication.failure(403,"ACCESS_NOT_CONFIGURED"));
    }
    void owns(PortalAuthentication.Actor actor,UUID id) {
        if(!access.ownsOrder(id,scope(actor,"tr"))) throw PortalAuthentication.failure(404,"ORDER_NOT_FOUND");
    }
    public Page<TrSummary> list(PortalAuthentication.Actor actor,String status,int page,int size) {
        String tr=scope(actor,"tr");
        var items=access.orderStates(tr,status,page,size).stream().map(state->{
            var d=service.detail(state.id());
            String product=d.fields().stream().filter(f->f.key().equals("product")).map(f->Objects.toString(f.value(),"")).findFirst().orElse("");
            return new TrSummary(d.id(),d.status(),d.version(),d.caseNumber(),d.trName(),d.trEmail(),d.email().subject(),
                    product,d.email().receivedAt(),d.clients().stream().map(c->Objects.toString(c.name(),c.accountNumber())).toList(),
                    d.flags().stream().filter(OrderValidation.Flag::blocking).count(),state.reference(),state.businessStatus(),
                    d.clients().stream().map(c->new TrClient(Objects.toString(c.name(),c.accountNumber()),c.accountNumber())).toList());
        }).toList();
        return new Page<>(items,page,size,access.count(tr,status));
    }
    private TrDetail present(OrderDtos.OrderDetail detail) {
        var state=access.orderState(detail.id());return new TrDetail(detail,state.reference(),state.businessStatus());
    }
    public TrDetail detail(PortalAuthentication.Actor actor,UUID id) { owns(actor,id);return present(service.detail(id)); }
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public TrDetail edit(PortalAuthentication.Actor actor,UUID id,OrderDtos.EditFieldsRequest request,String userProof) {
        owns(actor,id);
        return present(service.edit(id,request.version(),request.changes(),actor.auditId(),workflowActor(actor),
                userProof,this::requireWorkflowCommands,()->owns(actor,id)));
    }
    public EmailPreviewer.Preview preview(PortalAuthentication.Actor actor,UUID id) {
        owns(actor,id);return service.preview(id,new OrderEditor.Changes(null,null,null,false,null));
    }
    // Commands retain OrderService's commit-before-Workflow behavior and recheck mapping in its transaction.
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public TrDetail submit(PortalAuthentication.Actor actor,UUID id,OrderDtos.SubmitRequest request,String userProof) {
        requireWorkflowCommands();
        owns(actor,id);
        return present(service.submitAs(id,request.version(),request.templateVersions(),actor.auditId(),
                workflowActor(actor),userProof,()->owns(actor,id)));
    }
    private static String workflowActor(PortalAuthentication.Actor actor) {
        return EntraActor.of(actor.tenant().toString(),actor.object().toString());
    }
    public Page<PortalNoticeRepository.Notice> notices(PortalAuthentication.Actor actor,boolean accepted,int page,int size) {
        String firm=scope(actor,"eam");return new Page<>(notices.list(firm,accepted,page,size),page,size,notices.count(firm,accepted));
    }
    public void accept(PortalAuthentication.Actor actor,UUID id,int version) {
        String firm=scope(actor,"eam");
        UUID order=notices.orderForFirm(id,firm,version).orElseThrow(()->PortalAuthentication.failure(404,"NOTICE_NOT_FOUND"));
        orders.lock(order).orElseThrow(()->PortalAuthentication.failure(404,"NOTICE_NOT_FOUND"));
        var now=clock.instant();
        if(notices.accept(id,actor,now)) audit.record(order,"EAM_ACCEPTED",actor.auditId(),
                Map.of("noticeId",id,"orderVersion",version,"firm",firm),now);
    }
}
