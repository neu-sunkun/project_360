package com.uobkh.caseapi.configuration;

import com.uobkh.caseapi.common.GlobalExceptionHandler;
import com.uobkh.caseapi.workflow.WorkflowServiceClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConfigurationPublicationBoundaryTest {
    @Test
    void legacyCreateCannotMutatePublishedConfiguration() throws Exception {
        var configuration = mock(ConfigurationService.class);
        var access = mock(ConfigurationAuthoringAccess.class);
        when(access.current(any())).thenReturn(new ConfigurationAuthoringAccess.Actor("editor", true, false));
        var mvc = MockMvcBuilders.standaloneSetup(new ConfigurationController(configuration,
                        mock(WorkflowServiceClient.class), access))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(post("/api/v1/request-types").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"CASE","name":"Case","workflowDefinitionKey":"main","prefix":"CA","effectiveFrom":"2099-01-01"}
                        """))
                .andExpect(status().isConflict());
    }
}
