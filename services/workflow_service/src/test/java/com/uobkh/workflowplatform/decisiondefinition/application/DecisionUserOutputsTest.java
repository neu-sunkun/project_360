package com.uobkh.workflowplatform.decisiondefinition.application;

import com.uobkh.workflowplatform.decisiondefinition.domain.DecisionVersionEntity;
import com.uobkh.workflowplatform.decisiondefinition.infrastructure.DecisionVersionRepository;
import com.uobkh.workflowplatform.directory.DirectoryUser;
import com.uobkh.workflowplatform.directory.UserDirectory;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DecisionUserOutputsTest {
    static final String XML = """
        <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" xmlns:directory="https://uobkh.example/workflow-platform/dmn" id="defs" namespace="test">
        <decision id="route"><decisionTable id="table">
        <output id="user" name="approverUser" typeRef="string" directory:userSelection="directory"/>
        <rule id="r"><outputEntry id="entry"><text>"local-alice"</text></outputEntry></rule>
        </decisionTable></decision></definitions>
        """;
    @Test void resolvesCurrentContactEveryTimeWithoutChangingPublishedXml() {
        var directory = mock(UserDirectory.class);
        var versions = mock(DecisionVersionRepository.class);
        var version = mock(DecisionVersionEntity.class);
        when(version.getDmnXml()).thenReturn(XML);
        when(versions.findByFlowableDecisionKey("routing__v1")).thenReturn(Optional.of(version));
        when(directory.requireAvailable("local-alice")).thenReturn(
                new DirectoryUser("local-alice", "Alice Tan", "alice@example.com", true),
                new DirectoryUser("local-alice", "Alice Tan", "alice.new@example.com", true));
        var service = new DecisionUserOutputs(directory, versions);
        Map<String, Object> original = Map.of("approverUser", "local-alice");
        assertThat(service.enrich("routing__v1", original)).containsEntry("approverEmail", "alice@example.com");
        assertThat(service.enrich("routing__v1", original)).containsEntry("approverEmail", "alice.new@example.com");
        assertThat(original).hasSize(1);
        assertThat(service.enrich("routing__v1", Map.of())).containsEntry("approverEmail", null).containsEntry("approverName", null);
        verify(directory, times(2)).requireAvailable("local-alice");
    }
    @Test void rejectsCollidingCompanionOutputsAndInvalidUserCellExpressions() {
        var directory = mock(UserDirectory.class);
        var service = new DecisionUserOutputs(directory, mock(DecisionVersionRepository.class));
        var dmn = new DecisionDmnService(service);
        assertThatThrownBy(() -> dmn.prepare(XML.replace("<rule", "<output id=\"email\" name=\"approverEmail\" typeRef=\"string\"/><rule"), "key", 1, "Users"))
                .hasMessageContaining("conflict");
        assertThatThrownBy(() -> dmn.prepare(XML.replace("\"local-alice\"", "approverFromVariable"), "key", 1, "Users"))
                .hasMessageContaining("selected directory user");
    }
}
