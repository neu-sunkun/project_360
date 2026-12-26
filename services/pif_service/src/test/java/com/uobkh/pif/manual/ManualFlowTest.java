package com.uobkh.pif.manual;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.directory.LocalClientContacts;
import com.uobkh.pif.directory.LocalDirectory;
import com.uobkh.pif.order.OrderEditor;
import com.uobkh.pif.order.OrderTestData;
import com.uobkh.pif.order.OrderValidation;
import com.uobkh.pif.register.LocalRegister;
import com.uobkh.pif.sending.EmailPlanner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class ManualFlowTest {
    private ManualFlow flow;
    private String sample;

    @BeforeEach void setup() throws Exception {
        var base = OrderTestData.properties();
        var properties = new PifProperties(base.intake(), new PifProperties.Register(PifProperties.RegisterProvider.LOCAL,
                "classpath:register/local-register.json"), base.validation(), base.workflow(), base.sending(), base.notification(), base.messaging(), base.gateway());
        var resources = new DefaultResourceLoader();
        var json = JsonMapper.builder().findAndAddModules().build();
        var register = new LocalRegister(properties, resources, json);
        flow = new ManualFlow(register, new OrderEditor(register, new LocalDirectory(register), new LocalClientContacts(register)), new OrderValidation(properties), new EmailPlanner(properties),
                resources, json, Clock.systemUTC(), new com.uobkh.pif.extraction.BedrockProperties("ap-southeast-1", "test-model", false),
                properties.register().localFile(), properties.validation().mandatoryFields());
        try (var in = resources.getResource("classpath:manual-ui/sample-email.txt").getInputStream()) {
            sample = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test void extractReviewPreviewAndCaptureWithoutDelivery() {
        var extracted = extract(sample);
        assertThat(extracted.canCapture()).isTrue();
        assertThat(extracted.draft().order().caseId()).isNull();
        var preview = flow.preview(new ManualFlow.ReviewRequest(extracted.draft(), null));
        assertThat(preview.emails()).hasSize(2);
        var client = preview.emails().getFirst();
        var desk = preview.emails().getLast();
        assertThat(client.to().getFirst().email()).isEqualTo("lim.weijie@example.com");
        assertThat(client.textBody()).contains("16.57%", "150000").doesNotContain("99.5000%", "50bps upfront");
        assertThat(desk.textBody()).contains("99.5000%", "50bps upfront");
        var captured = flow.capture(new ManualFlow.CaptureRequest(preview.view().draft(), preview.previewHash(), true));
        assertThat(captured.view().draft().stage()).isEqualTo("CAPTURED");
        assertThat(captured.emails()).isEqualTo(preview.emails());
        assertThat(flow.capture(new ManualFlow.CaptureRequest(captured.view().draft(), captured.previewHash(), true)).emails())
                .isEqualTo(captured.emails());
        assertThatThrownBy(() -> flow.review(new ManualFlow.ReviewRequest(captured.view().draft(), null)))
                .isInstanceOf(ApiException.class).hasMessageContaining("closed");
    }

    @Test void missingRequiredTermBlocksCaptureAndEditInvalidatesPreview() {
        var missing = extract(sample.replace("Coupon %: 16.57%", ""));
        assertThat(missing.canCapture()).isFalse();
        var old = flow.preview(new ManualFlow.ReviewRequest(missing.draft(), null));
        assertThatThrownBy(() -> flow.capture(new ManualFlow.CaptureRequest(old.view().draft(), old.previewHash(), true)))
                .isInstanceOf(ApiException.class).hasMessageContaining("blocking");
        var edited = flow.review(new ManualFlow.ReviewRequest(missing.draft(),
                new OrderEditor.Changes(Map.of("coupon", "12.00%"), null, null, false, null)));
        assertThat(edited.canCapture()).isTrue();
        assertThat(edited.draft().order().version()).isEqualTo(2);
        assertThatThrownBy(() -> flow.capture(new ManualFlow.CaptureRequest(edited.draft(), old.previewHash(), true)))
                .isInstanceOf(ApiException.class).hasMessageContaining("Preview");
        var current = flow.preview(new ManualFlow.ReviewRequest(edited.draft(), null));
        assertThat(flow.capture(new ManualFlow.CaptureRequest(current.view().draft(), current.previewHash(), true)).view().draft().stage())
                .isEqualTo("CAPTURED");
    }

    @Test void wrongTrAccountIsBlockedAndReturnCapturesOnlyTheTrEmail() {
        var extracted = extract(sample);
        var changed = flow.review(new ManualFlow.ReviewRequest(extracted.draft(), new OrderEditor.Changes(null, null,
                List.of(new OrderEditor.ClientChange("2000789", "USD", new java.math.BigDecimal("150000"))), false, null)));
        assertThat(changed.canCapture()).isFalse();
        assertThat(changed.flags()).anyMatch(f -> f.code().equals("ACCOUNT_OF_ANOTHER_TR"));
        var returned = flow.returnOrder(new ManualFlow.ReturnRequest(changed.draft(), "Please check the account."));
        assertThat(returned.emails()).hasSize(1);
        assertThat(returned.emails().getFirst().to().getFirst().email()).isEqualTo("marcus.tan@example.com");
        assertThat(returned.emails().getFirst().textBody()).contains("Please check the account.");
        assertThat(returned.view().draft().stage()).isEqualTo("RETURNED");
    }

    @Test void providerMustBeExplicitAndWarningsNeedAcknowledgement() {
        assertThatThrownBy(() -> flow.extract(new ManualFlow.ExtractRequest("marcus.tan@example.com", "", sample, "other")))
                .isInstanceOf(ApiException.class);
        var original = extract(sample).draft();
        var report = original.report();
        var warned = new ManualFlow.Draft(original.order(), original.subject(), original.body(), new ManualFlow.Report(
                report.provider(), report.model(), report.evidence(), List.of("Conflicting source quotes."), 0, 0, 1),
                original.stage(), original.history(), original.captured());
        var preview = flow.preview(new ManualFlow.ReviewRequest(warned, null));
        assertThatThrownBy(() -> flow.capture(new ManualFlow.CaptureRequest(preview.view().draft(), preview.previewHash(), false)))
                .isInstanceOf(ApiException.class).hasMessageContaining("acknowledge");
    }

    @Test void unresolvedNamesStayVisibleAndCanBeRemovedDuringReview() {
        var extracted = extract(sample + "\nAlso client Avery Quinn.");
        assertThat(extracted.canCapture()).isFalse();
        assertThat(extracted.draft().order().clients()).anyMatch(c -> c.accountNumber().contains("Avery Quinn"));
        var fixed = flow.preview(new ManualFlow.ReviewRequest(extracted.draft(), new OrderEditor.Changes(null, null,
                List.of(new OrderEditor.ClientChange("1000123", "USD", new java.math.BigDecimal("150000"))), false, null)));
        assertThat(fixed.view().canCapture()).isTrue();
        assertThat(fixed.emails()).hasSize(2);
    }

    @Test void browserSuppliedClientIdentityIsResolvedAgainFromRegister() {
        var draft = extract(sample).draft();
        var forgedOrder = draft.order().withContent(draft.order().fields(), draft.order().underlyings(), List.of(
                new com.uobkh.pif.order.PifOrder.Client("1000123", "Wrong identity", "wrong@example.com", "TR101", true,
                        "USD", new java.math.BigDecimal("150000"))), draft.order().feeRemarks());
        var forged = new ManualFlow.Draft(forgedOrder, draft.subject(), draft.body(), draft.report(), draft.stage(), draft.history(), draft.captured());
        var preview = flow.preview(new ManualFlow.ReviewRequest(forged, null));
        assertThat(preview.emails().getFirst().to().getFirst().email()).isEqualTo("lim.weijie@example.com");
        assertThat(preview.emails().getFirst().textBody()).contains("Lim Wei Jie").doesNotContain("Wrong identity");
    }

    private ManualFlow.View extract(String body) {
        return flow.extract(new ManualFlow.ExtractRequest("marcus.tan@example.com", "Synthetic order", body, "RULE_BASED"));
    }
}
