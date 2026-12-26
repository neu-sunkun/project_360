package com.uobkh.pif.order;

import com.uobkh.pif.extraction.OrderExtractor.Source;
import com.uobkh.pif.order.OrderEditor.ClientChange;
import com.uobkh.pif.order.OrderEditor.ModelClientChange;
import com.uobkh.pif.order.OrderEditor.UnderlyingChange;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class OrderDtos {
    private OrderDtos() { }

    public record OrderSummary(UUID id, PifOrder.Status status, int version, String caseNumber, String trName,
                               String trEmail, String subject, String product, Instant receivedAt,
                               List<String> clientNames, long blockingChecks) { }

    public record OrderPage(List<OrderSummary> items, int page, int size, long totalElements) { }

    public record EmailView(String from, String subject, Instant receivedAt, String body, String htmlBody) {
        public EmailView(String from, String subject, Instant receivedAt, String body) {
            this(from, subject, receivedAt, body, null);
        }
    }

    /** Every catalogue field, set or not. {@code internal} fields reach only the Products Desk email. */
    public record FieldView(String key, String label, String value, Source source, boolean mandatory,
                            boolean internal) { }

    public record OrderDetail(UUID id, PifOrder.Status status, int version, Long caseId, String caseNumber,
                              String processInstanceId, String caseError, String trCode, String trName,
                              String trEmail, EmailView email, List<FieldView> fields,
                              List<PifOrder.Underlying> underlyings, List<PifOrder.Client> clients,
                              String feeRemarks, List<OrderValidation.Flag> flags, boolean canSubmit,
                              Integer submittedVersion, String submittedBy, Instant submittedAt,
                              Map<String, Integer> templateVersions, String returnNote, Instant sentAt,
                              List<OrderAuditRepository.AuditEvent> history, List<ModelClientView> modelClients,
                              List<com.uobkh.pif.extraction.ModelFields.Field> modelFields) {
        /** {@code modelFields}: the batch-test fields, in screen order, when the order is a batch extraction. */
        public OrderDetail(UUID id, PifOrder.Status status, int version, Long caseId, String caseNumber,
                           String processInstanceId, String caseError, String trCode, String trName,
                           String trEmail, EmailView email, List<FieldView> fields,
                           List<PifOrder.Underlying> underlyings, List<PifOrder.Client> clients,
                           String feeRemarks, List<OrderValidation.Flag> flags, boolean canSubmit,
                           Integer submittedVersion, String submittedBy, Instant submittedAt,
                           Map<String, Integer> templateVersions, String returnNote, Instant sentAt,
                           List<OrderAuditRepository.AuditEvent> history, List<ModelClientView> modelClients) {
            this(id, status, version, caseId, caseNumber, processInstanceId, caseError, trCode, trName, trEmail,
                    email, fields, underlyings, clients, feeRemarks, flags, canSubmit, submittedVersion, submittedBy,
                    submittedAt, templateVersions, returnNote, sentAt, history, modelClients, List.of());
        }

        public OrderDetail(UUID id, PifOrder.Status status, int version, Long caseId, String caseNumber,
                           String processInstanceId, String caseError, String trCode, String trName,
                           String trEmail, EmailView email, List<FieldView> fields,
                           List<PifOrder.Underlying> underlyings, List<PifOrder.Client> clients,
                           String feeRemarks, List<OrderValidation.Flag> flags, boolean canSubmit,
                           Integer submittedVersion, String submittedBy, Instant submittedAt,
                           Map<String, Integer> templateVersions, String returnNote, Instant sentAt,
                           List<OrderAuditRepository.AuditEvent> history) {
            this(id, status, version, caseId, caseNumber, processInstanceId, caseError, trCode, trName, trEmail,
                    email, fields, underlyings, clients, feeRemarks, flags, canSubmit, submittedVersion, submittedBy,
                    submittedAt, templateVersions, returnNote, sentAt, history, List.of());
        }
    }

    /** The fixed Bedrock fields, retained as literal per-client values for review. */
    /** One client's extracted values; {@code fields} are its product's, in order and under its labels. */
    public record ModelClientView(String clientKey, Map<String, String> values,
                                  Map<String, String> originalValues, List<String> missing,
                                  Map<String, String> sources,
                                  List<com.uobkh.pif.extraction.ModelFields.Field> fields) { }

    /**
     * A partial edit of the order at {@code version}. Omitted parts stay as they are. {@code fields} values that
     * are null or blank clear the field; {@code underlyings} and {@code clients} replace the whole list;
     * {@code feeRemarks} null or "" clears it.
     */
    public record EditFieldsRequest(@NotNull Integer version, Map<String, String> fields,
                                    List<UnderlyingChange> underlyings, List<ClientChange> clients,
                                    JsonNode feeRemarks, List<ModelClientChange> modelClients) {
        public EditFieldsRequest(Integer version, Map<String, String> fields, List<UnderlyingChange> underlyings,
                                 List<ClientChange> clients, JsonNode feeRemarks) {
            this(version, fields, underlyings, clients, feeRemarks, null);
        }

        public OrderEditor.Changes changes() {
            return OrderDtos.changes(fields, underlyings, clients, feeRemarks, modelClients);
        }
    }

    /** The reviewer's unsaved changes, in the same shape as an edit without the version; all parts optional. */
    public record PreviewRequest(Map<String, String> fields, List<UnderlyingChange> underlyings,
                                 List<ClientChange> clients, JsonNode feeRemarks, List<ModelClientChange> modelClients) {
        public PreviewRequest(Map<String, String> fields, List<UnderlyingChange> underlyings,
                              List<ClientChange> clients, JsonNode feeRemarks) {
            this(fields, underlyings, clients, feeRemarks, null);
        }

        OrderEditor.Changes changes() {
            return OrderDtos.changes(fields, underlyings, clients, feeRemarks, modelClients);
        }
    }

    /**
     * {@code templateVersions} are those of the preview the reviewer approved ({templateKey: version}); when they
     * are given and a template has changed since, Submit is refused so the reviewer previews again.
     */
    public record SubmitRequest(@NotNull Integer version, Map<String, Integer> templateVersions, String approvalToken) {
        public SubmitRequest(Integer version, Map<String, Integer> templateVersions) {
            this(version, templateVersions, null);
        }
    }

    public record ReturnRequest(@NotNull Integer version, @NotBlank @Size(max = 2000) String note) { }

    /** PIF ops' decision on a timed-out order: outcome RETRY, MARK_HANDLED or CANCEL, and why. */
    public record OpsDecisionRequest(@NotBlank String outcome, @NotBlank @Size(max = 2000) String note) { }

    private static OrderEditor.Changes changes(Map<String, String> fields, List<UnderlyingChange> underlyings,
                                               List<ClientChange> clients, JsonNode feeRemarks,
                                               List<ModelClientChange> modelClients) {
        // Absent: unchanged. JSON null: cleared. A string: set (blank clears).
        boolean sent = feeRemarks != null;
        String value = feeRemarks == null || feeRemarks.isNull() ? null : feeRemarks.asString();
        return new OrderEditor.Changes(fields, underlyings, clients, sent, value, modelClients);
    }
}
