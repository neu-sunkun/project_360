package com.uobkh.pif.order;

import com.uobkh.pif.bedrocktest.BedrockTestProperties;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.directory.Directory;
import com.uobkh.pif.order.OrderDtos.EditFieldsRequest;

import com.uobkh.pif.order.OrderDtos.OpsDecisionRequest;
import com.uobkh.pif.order.OrderDtos.SubmitRequest;
import com.uobkh.pif.workflow.CaseStarter;
import com.uobkh.pif.workflow.WorkflowClients;
import com.uobkh.pif.intake.InboundEmailRepository;
import com.uobkh.pif.sending.EmailPreviewer;
import com.uobkh.pif.sending.NotificationClient;
import com.uobkh.pif.config.PifProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The temporary review API: the Bedrock test's gate for everything, the order's own TR for edits and Submit, an ops role for ops decisions. */
class ReviewTestControllerTest {
    private static final String WORKFLOW_ACTOR = "entra-11111111-1111-4111-8111-111111111111-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    private static final String PROOF = "Bearer synthetic.proof.token";
    private static final UUID ORDER = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
    private static final String TR = "tr.one@uobkh.com";
    private static final String OTHER_TR = "tr.two@uobkh.com";
    private static final String TESTER = "tester@uobkh.com";

    private final OrderService service = mock(OrderService.class);
    private final CaseStarter cases = mock(CaseStarter.class);
    private final Directory directory = mock(Directory.class);

    private ReviewTestController controller(boolean enabled) {
        return controller(enabled, "pif-ops");
    }

    private ReviewTestController controller(boolean enabled, String opsRoles) {
        return controller(enabled, opsRoles, false);
    }

    private ReviewTestController controller(boolean enabled, String opsRoles, boolean uploaderActsAsTr) {
        return new ReviewTestController(service, cases, new OrderAccess(directory, opsRoles, uploaderActsAsTr),
                new BedrockTestProperties(enabled, List.of("superadmin"), "tr.test@example.com", null));
    }

    private static MockHttpServletRequest roles(String... roles) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(GatewayAuthentication.ROLES, List.of(roles));
        request.setAttribute("pif.workflowActor", WORKFLOW_ACTOR);
        return request;
    }

    private static int status(Throwable error) {
        return ((ApiException) error).status().value();
    }

    @Test
    void configTellsTheUiWhetherTheCallerIsPifOps() {
        var ops = controller(true).config(roles("superadmin", "pif-ops"), "ops@uobkh.com");
        assertThat(ops.actor()).isEqualTo("ops@uobkh.com");
        assertThat(ops.canOpsDecide()).isTrue();
        assertThat(ops.modelFields()).extracting(ReviewTestController.ModelFieldView::key)
                .startsWith("structureType").endsWith("clientId")
                .hasSize(com.uobkh.pif.extraction.ModelFields.FIELDS.size());
        assertThat(controller(true).config(roles("superadmin"), "ops@uobkh.com").canOpsDecide()).isFalse();
    }

    @Test
    void configGivesThePageEveryProductsFieldsSoAProductChangeRedrawsAtOnce() {
        var products = controller(true).config(roles("superadmin"), "tr@uobkh.com").products();

        assertThat(products).extracting(ReviewTestController.ProductView::code).containsExactly("FCN", "SDFCN", "SDAC",
                "ACCU", "DECU", "BEN", "ELN", "PUT", "CALL", "TWINWIN", "PHOENIX", "DIGITAL", "DRAN");
        var accumulator = products.stream().filter(product -> product.code().equals("ACCU")).findFirst().orElseThrow();
        assertThat(accumulator.name()).isEqualTo("Accumulator");
        assertThat(accumulator.fields()).extracting(ReviewTestController.ModelFieldView::label)
                .startsWith("Product", "No. of shares per day before leverage").endsWith("Leverage Factor", "Client ID");
        assertThat(accumulator.fields().getFirst().allowed()).hasSize(13);
    }

    @Test
    void anOrdersAccessTellsTheUiWhetherTheCallerIsItsTr() {
        orderOf("T01");
        dealers(TR, tr("T01"));
        dealers(OTHER_TR, tr("T02"));

        assertThat(controller(true).access(roles("superadmin"), ORDER, TR).canDecide()).isTrue();
        assertThat(controller(true).access(roles("superadmin"), ORDER, OTHER_TR).canDecide()).isFalse();
        assertThatThrownBy(() -> controller(true).access(roles("ta"), ORDER, TR))
                .satisfies(error -> assertThat(status(error)).isEqualTo(403));
    }

    @Test
    void offIsNotFoundAndAMissingRoleIsForbiddenForEveryRoute() {
        assertThatThrownBy(() -> controller(false).get(roles("superadmin"), ORDER))
                .satisfies(error -> assertThat(status(error)).isEqualTo(404));
        assertThatThrownBy(() -> controller(true).list(roles("ta"), null, 0, 25))
                .satisfies(error -> assertThat(status(error)).isEqualTo(403));
        assertThatThrownBy(() -> controller(true).submit(roles("ta"), ORDER, new SubmitRequest(1, Map.of()), TR))
                .satisfies(error -> assertThat(status(error)).isEqualTo(403));
        verifyNoInteractions(service, cases);
    }

    private void orderOf(String trCode) {
        orderOf(trCode, null);
    }

    private void orderOf(String trCode, String uploadedBy) {
        when(service.owner(ORDER)).thenReturn(new OrderAccess.Owner(trCode, uploadedBy));
    }

    @Test
    void withTheDevFlagTheTesterWhoUploadedASampleEmailMayActAsItsTrButNobodyElseMay() {
        orderOf("T01", TESTER);
        dealers(OTHER_TR, tr("T02"));
        var submit = new SubmitRequest(3, Map.of(), "preview-token");
        var dev = controller(true, "pif-ops", true);

        assertThat(dev.access(roles("superadmin"), ORDER, TESTER).canDecide()).isTrue();
        dev.submit(roles("superadmin"), ORDER, submit, TESTER);
        verify(service).submitReviewed(ORDER, 3, "preview-token", TESTER, WORKFLOW_ACTOR, null);

        assertThat(dev.access(roles("superadmin"), ORDER, OTHER_TR).canDecide()).isFalse();
        assertThatThrownBy(() -> dev.submit(roles("superadmin"), ORDER, submit, OTHER_TR))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_ORDER_TR"));
    }

    @Test
    void theDevUploaderOverrideKeepsAnUnresolvedDraftEditableButNotForOtherUsers() {
        orderOf(null, TESTER);
        var dev = controller(true, "pif-ops", true);

        assertThat(dev.access(roles("superadmin"), ORDER, TESTER).canDecide()).isTrue();
        var edit = new EditFieldsRequest(1, Map.of("tenor", "6M"), null, null, null);
        dev.edit(roles("superadmin"), ORDER, edit, TESTER);
        verify(service).edit(ORDER, 1, edit.changes(), TESTER, WORKFLOW_ACTOR, null);

        assertThat(dev.access(roles("superadmin"), ORDER, OTHER_TR).canDecide()).isFalse();
        assertThatThrownBy(() -> dev.edit(roles("superadmin"), ORDER, edit, OTHER_TR))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_ORDER_TR"));
    }

    @Test
    void withoutTheDevFlagTheTesterWhoUploadedASampleEmailIsNotItsTr() {
        orderOf("T01", TESTER);
        dealers(TESTER);

        assertThat(controller(true).access(roles("superadmin"), ORDER, TESTER).canDecide()).isFalse();
        assertThatThrownBy(() -> controller(true).submit(roles("superadmin"), ORDER, new SubmitRequest(3, Map.of()), TESTER))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_ORDER_TR"));
        verify(service, never()).submitReviewed(any(), anyInt(), any(), any(), any(), any());
    }

    private void dealers(String email, Directory.Dealer... dealers) {
        when(directory.dealersByEmail(email)).thenReturn(List.of(dealers));
    }

    private static Directory.Dealer tr(String code) {
        return new Directory.Dealer(code, Directory.Kind.TR, true);
    }

    @Test
    void onlyTheOrdersOwnTrMayEditIt() {
        orderOf("T01");
        dealers(TR, tr("T01"));
        dealers(OTHER_TR, tr("T02"));
        var edit = new EditFieldsRequest(1, Map.of("tenor", "6M"), null, null, null);

        assertThatThrownBy(() -> controller(true).edit(roles("superadmin"), ORDER, edit, OTHER_TR))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(403);
                    assertThat(e.code()).isEqualTo("NOT_ORDER_TR");
                });
        verify(service, never()).edit(any(), anyInt(), any(), any(), any(), any());

        controller(true).edit(roles("superadmin"), ORDER, edit, TR);
        verify(service).edit(ORDER, 1, edit.changes(), TR, WORKFLOW_ACTOR, null);
    }

    @Test
    void onlyTheOrdersOwnTrMaySubmitItAndSuperadminIsNoSubstitute() {
        orderOf("T01");
        dealers(OTHER_TR, tr("T02"));
        dealers(TR, tr("T01"));
        var submit = new SubmitRequest(3, Map.of("pif.order-desk", 2), "approved-preview");

        assertThatThrownBy(() -> controller(true).submit(roles("superadmin", "pif-ops"), ORDER, submit, OTHER_TR))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_ORDER_TR"));
        verify(service, never()).submitReviewed(any(), anyInt(), any(), any(), any(), any());

        controller(true).submit(roles("superadmin"), ORDER, submit, TR);
        verify(service).submitReviewed(ORDER, 3, "approved-preview", TR, WORKFLOW_ACTOR, null);
    }

    @Test
    void anInactiveOrEamDealerCodeDoesNotMakeTheCallerTheOrdersTr() {
        orderOf("E01");
        dealers(TR, new Directory.Dealer("E01", Directory.Kind.EAM, true));
        dealers(OTHER_TR, new Directory.Dealer("E01", Directory.Kind.TR, false));
        var submit = new SubmitRequest(3, Map.of());

        assertThatThrownBy(() -> controller(true).submit(roles("superadmin"), ORDER, submit, TR))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_ORDER_TR"));
        assertThatThrownBy(() -> controller(true).submit(roles("superadmin"), ORDER, submit, OTHER_TR))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_ORDER_TR"));
        verify(service, never()).submitReviewed(any(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void anUnreachableDirectoryIsAskedAgainLaterNotReadAsNotTheTr() {
        orderOf("T01");
        when(directory.dealersByEmail(TR)).thenThrow(new Directory.Unavailable("mastersearch is down"));

        assertThatThrownBy(() -> controller(true).submit(roles("superadmin"), ORDER, new SubmitRequest(3, Map.of()), TR))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(503);
                    assertThat(e.code()).isEqualTo("DIRECTORY_UNAVAILABLE");
                });
        verify(service, never()).submitReviewed(any(), anyInt(), any(), any(), any(), any());
    }

    @Test
    void caseRetryDelegatesToTheIntakeRoute() {
        controller(true).startCase(roles("superadmin"), ORDER);
        verify(cases).startFromMailbox(ORDER);
    }

    @Test
    void theTrCannotReturnTheirOwnOrderSoThereIsNoReturnRoute() throws Exception {
        MockMvc http = MockMvcBuilders.standaloneSetup(controller(true)).build();
        http.perform(post("/api/pif-test/reviews/orders/{id}/return", ORDER)
                        .requestAttr(GatewayAuthentication.ROLES, List.of("superadmin"))
                        .requestAttr(GatewayAuthentication.ACTOR, TR)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":3,\"note\":\"Wrong tenor\"}"))
                .andExpect(MockMvcResultMatchers.status().isNotFound());
        verifyNoInteractions(service);
    }

    @Test
    void opsDecisionsAndTheOpsListAreBehindTheSameGateAndDelegateToTheService() {
        assertThatThrownBy(() -> controller(true).opsDecision(roles("ta"), ORDER, new OpsDecisionRequest("RETRY", "Broker was down"), TR))
                .satisfies(error -> assertThat(status(error)).isEqualTo(403));
        assertThatThrownBy(() -> controller(true).opsOrders(roles("ta")))
                .satisfies(error -> assertThat(status(error)).isEqualTo(403));
        verifyNoInteractions(service);

        controller(true).opsDecision(roles("superadmin", "pif-ops"), ORDER, new OpsDecisionRequest("RETRY", "Broker was down"), "ops@uobkh.com");
        verify(service).opsDecision(ORDER, "RETRY", "Broker was down", "ops@uobkh.com", WORKFLOW_ACTOR, null);
        controller(true).opsOrders(roles("superadmin"));
        verify(service).waitingOnOps();
    }

    @Test
    void onlyACallerWithAnOpsRoleMayDecideATimedOutOrderWhateverTheirName() {
        var decision = new OpsDecisionRequest("RETRY", "Broker was down");
        assertThatThrownBy(() -> controller(true).opsDecision(roles("superadmin"), ORDER, decision, "ops@uobkh.com"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status().value()).isEqualTo(403);
                    assertThat(e.code()).isEqualTo("OPS_NOT_ALLOWED");
                });
        verifyNoInteractions(service);

        controller(true).opsDecision(roles("superadmin", "pif-ops"), ORDER, decision, "anyone@uobkh.com");
        verify(service).opsDecision(ORDER, "RETRY", "Broker was down", "anyone@uobkh.com", WORKFLOW_ACTOR, null);
    }

    @Test
    void noOpsRoleConfiguredMeansNoOneMayDecideATimedOutOrder() {
        assertThatThrownBy(() -> controller(true, " ").opsDecision(roles("superadmin", "pif-ops"), ORDER,
                new OpsDecisionRequest("CANCEL", "Client withdrew"), "ops@uobkh.com"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("OPS_NOT_ALLOWED"));
        verifyNoInteractions(service);
    }

    @Test
    void opsDecisionAuthorizesWithCanonicalActor() {
        var fixture = new CommandFixture();
        var submitted = mock(PifOrder.class);
        when(submitted.status()).thenReturn(PifOrder.Status.SUBMITTED);
        when(submitted.caseId()).thenReturn(41L);
        when(submitted.processInstanceId()).thenReturn("proc-1");
        when(fixture.orders.find(ORDER)).thenReturn(Optional.of(submitted));
        var variables = Map.<String, Object>of("pifOpsOutcome", "RETRY", "pifOpsNote", "Broker was down");
        var decision = new WorkflowClients.WorkflowDecision("cmd", "proc-1", 41L, "task",
                "resolveSendTimeout", "PIF-1", 1, variables, WORKFLOW_ACTOR);
        when(fixture.workflow.prepareDecision(decision.taskKey(), "proc-1", 41L, variables, WORKFLOW_ACTOR))
                .thenReturn(decision);
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "TASK_ROLE_REQUIRED", "You don't have the role for this step."))
                .when(fixture.workflow).authorize(decision, PROOF);
        var request = roles("superadmin", "pif-ops");
        request.addHeader(GatewayAuthentication.USER_PROOF, PROOF);

        assertThatThrownBy(() -> fixture.controller.opsDecision(request, ORDER,
                new OpsDecisionRequest("RETRY", "Broker was down"), TR))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.code()).isEqualTo("TASK_ROLE_REQUIRED"));
        verify(fixture.workflow).authorize(decision, PROOF);
        verifyNoInteractions(fixture.transactions, fixture.audit);
    }

    @Test
    void editThatCompletesNoTaskSkipsAuthorize() {
        var fixture = new CommandFixture();
        dealers(TR, tr("TR101"));
        var order = OrderTestData.order();
        when(fixture.orders.owner(ORDER)).thenReturn(Optional.of(new OrderAccess.Owner("TR101", null)));
        when(fixture.orders.find(ORDER)).thenReturn(Optional.of(order));
        when(fixture.orders.lock(ORDER)).thenReturn(Optional.of(order));
        var edit = new EditFieldsRequest(1, Map.of("tenor", "9M"), null, null, null);
        when(fixture.editor.apply(any(), any())).thenReturn(new OrderEditor.Result(order, List.of(Map.of("field", "tenor"))));
        when(fixture.orders.updateContent(any(), anyInt(), any())).thenReturn(true);
        when(fixture.transactions.execute(any())).thenAnswer(call ->
                call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));

        fixture.controller.edit(roles("superadmin"), ORDER, edit, TR);

        verify(fixture.audit).record(any(), org.mockito.ArgumentMatchers.eq("EDITED"), any(), any(), any());
        verifyNoInteractions(fixture.workflow);
    }

    @Test
    void unchangedReturnedFieldsSkipAuthorize() {
        var fixture = new CommandFixture();
        dealers(TR, tr("TR101"));
        var order = mock(PifOrder.class);
        when(order.status()).thenReturn(PifOrder.Status.RETURNED);
        when(order.version()).thenReturn(1);
        when(fixture.orders.owner(ORDER)).thenReturn(Optional.of(new OrderAccess.Owner("TR101", null)));
        when(fixture.orders.find(ORDER)).thenReturn(Optional.of(order));
        when(fixture.orders.lock(ORDER)).thenReturn(Optional.of(order));
        var edit = new EditFieldsRequest(1, Map.of("tenor", "6M"), null, null, null);
        when(fixture.editor.apply(any(), any())).thenReturn(new OrderEditor.Result(order, List.of()));
        when(fixture.transactions.execute(any())).thenAnswer(call ->
                call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));

        fixture.controller.edit(roles("superadmin"), ORDER, edit, TR);

        verifyNoInteractions(fixture.workflow, fixture.audit);
    }

    private final class CommandFixture {
        final OrderRepository orders = mock(OrderRepository.class);
        final OrderAuditRepository audit = mock(OrderAuditRepository.class);
        final OrderEditor editor = mock(OrderEditor.class);
        final WorkflowClients workflow = mock(WorkflowClients.class);
        final TransactionTemplate transactions = mock(TransactionTemplate.class);
        final ReviewTestController controller;

        CommandFixture() {
            var properties = new Binder(new MapConfigurationPropertySource(Map.of())).bindOrCreate("pif", PifProperties.class);
            var orderService = spy(new OrderService(orders, mock(WorkflowDecisionRepository.class), audit,
                    mock(InboundEmailRepository.class), new OrderValidation(properties), editor, mock(EmailPreviewer.class),
                    mock(NotificationClient.class), workflow, transactions, properties, Clock.systemUTC()));
            doReturn(null).when(orderService).detail(ORDER);
            controller = new ReviewTestController(orderService, cases, new OrderAccess(directory, "pif-ops", false),
                    new BedrockTestProperties(true, List.of("superadmin"), "tr.test@example.com", null));
        }
    }
}
