package com.uobkh.workflowplatform.live;

import com.uobkh.workflowplatform.access.*;
import com.uobkh.workflowplatform.workflowexecution.application.*;
import com.uobkh.workflowplatform.workflowexecution.api.*;
import com.uobkh.workflowplatform.workflowdefinition.api.WorkflowCatalogController;
import com.uobkh.workflowplatform.workflowtask.application.WorkflowTaskService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import java.nio.file.*;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class InternalCaseWorkflowTest {
    @TempDir Path directory;
    @Test void privateProjectionRequiresServiceKeyAndNativeCaseOrigin()throws Exception{
        String key="test-only-case-service-key-1234567890";Path file=directory.resolve("case.key");Files.writeString(file,key);
        var access=mock(WorkflowCaseAccess.class);var service=mock(WorkflowExecutionService.class);
        var controller=new InternalCaseWorkflowController(new RecoveryAuthorization("",file.toString()),access,service,
                mock(WorkflowExecutionController.class),mock(WorkflowCatalogController.class),mock(WorkflowTaskService.class));
        assertThatThrownBy(()->controller.runtime(null,"process")).hasMessageContaining("authenticated internal");
        verifyNoInteractions(access,service);
        var root=mock(HistoricProcessInstance.class);when(access.root("process")).thenReturn(root);
        when(root.getReferenceType()).thenReturn("TEST");
        assertThatThrownBy(()->controller.runtime(key,"process")).hasMessageContaining("Case execution not found");
        verifyNoInteractions(service);
        when(root.getReferenceType()).thenReturn("CASE");controller.runtime(key,"process");verify(service).get("process");
        var body=new StartProcessRequest("workflow",null,"reference",Map.of(),ExecutionOrigin.API,null);
        assertThatThrownBy(()->controller.start(key,body,new MockHttpServletRequest())).hasMessageContaining("native case reference");
        verify(service,never()).start(any(),any(),any());
    }
}
