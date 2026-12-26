package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.extraction.Instructions;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.Reasoning;
import com.uobkh.pif.extraction.MemoryInstructionStore;
import com.uobkh.pif.extraction.InstructionsRepository;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.config.PifProperties;
import com.uobkh.pif.extraction.BedrockProperties;
import com.uobkh.pif.intake.EmailParser;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BedrockTestControllerTest {
    private static final String GPT = "global.openai.gpt-5.6-sol";
    private static final String CLAUDE = "anthropic.claude-sonnet-5";
    private final List<String> calls = new ArrayList<>();
    private final List<Reasoning> reasoning = new ArrayList<>();
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-29T02:00:00Z"), ZoneOffset.UTC);
    private final JsonMapper json = JsonMapper.builder().findAndAddModules().build();
    private final Instructions instructions = new Instructions(new MemoryInstructionStore(), json, clock);

    @Test
    void returnsOriginalHtmlForDisplayAlongsideThePlainTextUsedForExtraction() {
        String html = "<table><tr><td>Coupon</td><td>12%</td></tr></table>";
        var response = controller(true, true).extract(new BedrockTestController.TestRequest("HTML order", null,
                html, GraphMimeMessage.Format.HTML, null, null, null, null, null), superadmin(), "tr.one").getBody();
        assertThat(response.email().htmlBody()).contains(html);
        assertThat(response.email().textBody()).contains("Coupon\t12%").doesNotContain("<table");
        assertThat(calls).singleElement().asString().doesNotContain("<table");
    }

    @Test
    void offersTheConfiguredModelsDefaultPromptAndFields() {
        var config = controller(true, true).config(superadmin()).getBody();

        assertThat(config.models()).extracting(BedrockTestProperties.Model::id).containsExactly(GPT, CLAUDE);
        assertThat(config.defaultModel()).isEqualTo(GPT);
        assertThat(config.defaultPrompt()).isEqualTo(ModelExtractor.DEFAULT_PROMPT);
        // Every product's fields, one box each; the product decides which ones it uses.
        assertThat(config.fields()).extracting(BedrockTestController.FieldView::label).startsWith("Product")
                .endsWith("Client ID").hasSize(com.uobkh.pif.extraction.ModelFields.FIELDS.size());
        assertThat(config.fields().getFirst().allowed())
                .containsExactlyElementsOf(com.uobkh.pif.extraction.ProductCatalog.codes());
        assertThat(config.reasoning().thinking()).containsExactly("adaptive", "disabled");
        assertThat(config.reasoning().effort()).containsExactly("low", "medium", "high", "xhigh", "max");
        // Nothing saved yet: both texts are the built-in ones.
        assertThat(config.instructions().prompt().builtIn()).isTrue();
        assertThat(config.instructions().prompt().version()).isNull();
        assertThat(config.instructions().contract().value()).isEqualTo(config.instructions().builtInContract())
                .startsWith("Output contract:");
    }

    @Test
    void aSavedPromptAndContractBecomeTheDefaultForTheNextExtraction() {
        var controller = controller(true, true);
        var prompt = controller.save("prompt", new BedrockTestController.SaveInstruction("Saved prompt.", null),
                superadmin(), "tr.one").getBody();
        controller.save("contract", new BedrockTestController.SaveInstruction("Saved contract.", null), superadmin(),
                "tr.one");

        var config = controller.config(superadmin()).getBody();
        assertThat(config.defaultPrompt()).isEqualTo("Saved prompt.");
        assertThat(config.instructions().prompt()).satisfies(text -> {
            assertThat(text.builtIn()).isFalse();
            assertThat(text.version()).isEqualTo(prompt.version());
            assertThat(text.savedBy()).isEqualTo("tr.one");
        });
        assertThat(config.instructions().builtInPrompt()).isEqualTo(ModelExtractor.DEFAULT_PROMPT);

        var extraction = controller.extract(request(null, null), superadmin(), "tr.one").getBody().extraction();
        assertThat(calls).singleElement().asString().startsWith(GPT + "|Saved prompt.|Saved contract.|");
        assertThat(extraction.customPrompt()).isFalse();
        assertThat(extraction.customContract()).isFalse();
        assertThat(extraction.request().system().getFirst().text()).isEqualTo("Saved prompt.\n\nSaved contract.");
    }

    @Test
    void anEditedContractIsUsedForThatRequestOnly() {
        var controller = controller(true, true);
        var edited = controller.extract(new BedrockTestController.TestRequest(null, null, "Issuer: SocGen", null, null,
                null, "Edited contract.", "disabled", "low"), superadmin(), "tr.one").getBody().extraction();
        assertThat(reasoning).containsExactly(new Reasoning("disabled", "low"));
        assertThat(edited.reasoning()).isEqualTo(new Reasoning("disabled", "low"));

        assertThat(edited.customContract()).isTrue();
        assertThat(edited.customPrompt()).isFalse();
        assertThat(calls).singleElement().asString().contains("|Edited contract.|");
        assertThat(controller.config(superadmin()).getBody().instructions().contract().builtIn()).isTrue();
    }

    @Test
    void aSaveBasedOnAnOlderVersionIsAConflictAndBlankOrUnknownTextsAreRefused() {
        var controller = controller(true, true);
        var first = controller.save("prompt", new BedrockTestController.SaveInstruction("One.", null), superadmin(),
                "tr.one").getBody();
        controller.save("prompt", new BedrockTestController.SaveInstruction("Two.", first.version()), superadmin(),
                "tr.two");

        // Someone loaded "One." and saves over "Two." without seeing it.
        assertStatus(() -> controller.save("prompt", new BedrockTestController.SaveInstruction("Three.",
                first.version()), superadmin(), "tr.one"), HttpStatus.CONFLICT);
        assertStatus(() -> controller.save("prompt", new BedrockTestController.SaveInstruction("Three.", null),
                superadmin(), "tr.one"), HttpStatus.CONFLICT);
        assertThat(controller.config(superadmin()).getBody().defaultPrompt()).isEqualTo("Two.");
        assertStatus(() -> controller.save("contract", new BedrockTestController.SaveInstruction(" ", null),
                superadmin(), "tr.one"), HttpStatus.BAD_REQUEST);
        assertStatus(() -> controller.save("model", new BedrockTestController.SaveInstruction("x", null),
                superadmin(), "tr.one"), HttpStatus.NOT_FOUND);
        assertStatus(() -> controller(false, true).save("prompt", new BedrockTestController.SaveInstruction("x", null),
                superadmin(), "tr.one"), HttpStatus.NOT_FOUND);
    }

    @Test
    void offersOnlyPifsApplicationInferenceProfileUnlessModelsAreConfigured() {
        assertThat(new BedrockTestProperties(true, List.of("superadmin"), "tr.test@example.com", null).models())
                .extracting(BedrockTestProperties.Model::id).containsExactly(BedrockProperties.DEFAULT_MODEL);
    }

    @Test
    void extractsWithTheChosenModelAndPromptFromTheParsedGraphStyleEmail() {
        var response = controller(true, true).extract(new BedrockTestController.TestRequest(" FCN order ", null,
                "Issuer: SocGen\nCoupon: 16.57%", null, CLAUDE, "Only the coupon, please.", null, null, null), superadmin(), "tr.one")
                .getBody();

        // MIME lines end in CRLF, so the model gets CRLF, as it will from Graph.
        assertThat(calls).containsExactly(CLAUDE + "|Only the coupon, please.|" + instructions.contract().value()
                + "|FCN order|Issuer: SocGen\r\nCoupon: 16.57%");
        assertThat(response.extraction().model()).isEqualTo(CLAUDE);
        assertThat(response.extraction().modelLabel()).isEqualTo("Claude Sonnet 5 (Singapore)");
        assertThat(response.extraction().customPrompt()).isTrue();
        assertThat(response.extraction().clients()).singleElement().satisfies(client -> {
            assertThat(client.values()).containsEntry("couponRate", "16.57%");
            assertThat(client.missing()).contains("clientId");
        });
        assertThat(response.email().from()).isEqualTo("tr.test@example.com");
        assertThat(response.email().mime()).contains("multipart/alternative");
        // The screen shows exactly what went to Bedrock: model, prompt + contract, cache point, tagged email.
        var sent = response.extraction().request();
        assertThat(sent.modelId()).isEqualTo(CLAUDE);
        assertThat(sent.system().getFirst().text()).startsWith("Only the coupon, please.\n\nOutput contract");
        assertThat(sent.system().get(1).cachePoint()).containsEntry("type", "default");
        assertThat(sent.messages().getFirst().content().getFirst().get("text"))
                .isEqualTo("<subject>\nFCN order\n</subject>\n<email_body>\nIssuer: SocGen\r\nCoupon: 16.57%\n</email_body>");
    }

    @Test
    void aFailedExtractionStillShowsTheRequestThatWasSent() {
        var response = controller(true, true).failed(new BedrockTestController.FailedExtraction(
                new ModelExtractor.ReplyRejected("The model's reply was null.", "null"),
                new ModelExtractor(JsonMapper.builder().build()).sentRequest(GPT, "Prompt", "Contract", Reasoning.DEFAULT, "Subject",
                        "Body")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody().code()).isEqualTo("EXTRACTION_NOT_JSON");
        assertThat(response.getBody().details()).containsExactly("null");
        assertThat(response.getBody().request().messages().getFirst().content().getFirst().get("text"))
                .contains("<email_body>\nBody\n</email_body>");
    }

    @Test
    void anExtractionErrorIsRethrownWithTheRequest() {
        var controller = controller(true, true);
        assertThatThrownBy(() -> controller.extract(new BedrockTestController.TestRequest(null, null, "FAIL", null,
                null, null, null, null, null), superadmin(), "tr.one"))
                .isInstanceOf(BedrockTestController.FailedExtraction.class)
                .satisfies(error -> assertThat(((BedrockTestController.FailedExtraction) error).request.modelId())
                        .isEqualTo(GPT));
    }

    @Test
    void defaultsToTheFirstModelAndTheDefaultPrompt() {
        var response = controller(true, true).extract(request(null, " "), superadmin(), "tr.one").getBody();
        assertThat(calls).singleElement().asString().startsWith(GPT + "|" + ModelExtractor.DEFAULT_PROMPT + "|");
        assertThat(response.extraction().customPrompt()).isFalse();
    }

    @Test
    void refusesAModelThatIsNotOffered() {
        assertStatus(() -> controller(true, true).extract(request("amazon.titan-text-express-v1", null), superadmin(),
                "tr.one"), HttpStatus.BAD_REQUEST);
        assertThat(calls).isEmpty();
    }

    @Test
    void isOffUnlessEnabledAndNeedsAnAllowedRole() {
        assertStatus(() -> controller(false, true).config(superadmin()), HttpStatus.NOT_FOUND);
        assertStatus(() -> controller(false, true).extract(request(null, null), superadmin(), "tr.one"),
                HttpStatus.NOT_FOUND);
        var other = new MockHttpServletRequest();
        other.setAttribute(GatewayAuthentication.ROLES, List.of("ta"));
        assertStatus(() -> controller(true, true).config(other), HttpStatus.FORBIDDEN);
        assertStatus(() -> controller(true, true).extract(request(null, null), new MockHttpServletRequest(), "tr.one"),
                HttpStatus.FORBIDDEN);
        assertStatus(() -> controller(true, false).extract(request(null, null), superadmin(), "tr.one"),
                HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(calls).isEmpty();
    }

    @Test
    void rejectsAnInvalidSender() {
        assertStatus(() -> controller(true, true).extract(new BedrockTestController.TestRequest(null, "not an address",
                "Issuer: SocGen", null, null, null, null, null, null), superadmin(), "tr.one"), HttpStatus.BAD_REQUEST);
        assertStatus(() -> controller(true, true).extract(new BedrockTestController.TestRequest(null, null,
                "Issuer: SocGen", null, null, null, null, "sometimes", null), superadmin(), "tr.one"), HttpStatus.BAD_REQUEST);
    }

    private BedrockTestController controller(boolean enabled, boolean bedrockEnabled) {
        PifProperties properties = new PifProperties(new PifProperties.Intake("pif-orders@example.com",
                PifProperties.MailboxProvider.NONE, "", 1, 1, true, List.of(), List.of()), null, null, null, null, null,
                null, null);
        ModelExtractor extractor = new ModelExtractor(json, region -> { throw new AssertionError("no Bedrock calls"); }) {
            @Override
            public Result extract(String region, String model, String prompt, String contract, Reasoning chosen, String subject,
                           String body) {
                reasoning.add(chosen);
                calls.add(model + "|" + prompt + "|" + contract + "|" + subject + "|" + body);
                if (body.strip().equals("FAIL")) throw new ReplyRejected("The model's reply was null.", "null");
                var values = new LinkedHashMap<String, String>();
                ModelFields.FIELDS.forEach(field -> values.put(field.key(), null));
                values.put("couponRate", "16.57%");
                return new Result(List.of(new Client(values, ModelFields.FIELDS.stream().map(ModelFields.Field::key)
                        .filter(key -> !key.equals("couponRate")).toList())), List.of(), "[{}]", new Tokens(10, 5, 0, 0));
            }
        };
        return new BedrockTestController(new BedrockTestProperties(enabled, List.of("superadmin"),
                "tr.test@example.com", List.of(new BedrockTestProperties.Model(GPT, "GPT-5.6 (global routing)"),
                        new BedrockTestProperties.Model(CLAUDE, "Claude Sonnet 5 (Singapore)"))),
                new EmailParser(clock), properties,
                new BedrockProperties("ap-southeast-1", GPT, bedrockEnabled), clock, extractor, instructions);
    }

    private static BedrockTestController.TestRequest request(String model, String prompt) {
        return new BedrockTestController.TestRequest(null, null, "Issuer: SocGen", null, model, prompt, null, null, null);
    }

    private static MockHttpServletRequest superadmin() {
        var request = new MockHttpServletRequest();
        request.setAttribute(GatewayAuthentication.ROLES, List.of("sup", "superadmin"));
        return request;
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).status()).isEqualTo(status));
    }
}
