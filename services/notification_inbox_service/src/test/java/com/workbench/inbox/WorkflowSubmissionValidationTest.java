package com.workbench.inbox;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class WorkflowSubmissionValidationTest {
  @Test void rejectsInvalidSubmissionsBeforeWriting() {
    var repository=mock(InboxRepository.class);
    var service=new InboxService(repository,null);
    var invalid=Map.<String,List<?>>of(
        "eventId",List.of("1-2-3-4-5"),
        "definitionId",List.of("missing"),
        "kind",List.of("CASE","workflow"),
        "definitionName",List.of(" ","N".repeat(201),"Name\n","Name\u0007","Name\u202e"),
        "revision",List.of(0,-1,1.5,"1",new java.math.BigInteger("9223372036854775808")),
        "createdAt",List.of("yesterday",Instant.now().plusSeconds(120).toString()),
        "recipients",List.of("fixture:alice",List.of(),List.of("fixture:alice"," "),List.of("fixture:"+"x".repeat(193)),
            List.of("fixture:alice","missing-provider"),List.of("Fixture:alice"),List.of("fixture:alice smith"),
            List.of("fixture:alice\u0000"),List.of(42),Collections.nCopies(501,"fixture:alice")));
    invalid.forEach((key,values) -> {
      for (Object value : values) {
        var event=InboxIntegrationTest.submission("WORKFLOW","fixture:alice");
        event.put(key,value);
        assertEquals(400,assertThrows(InboxException.class,() -> service.workflowSubmission(event),key).status);
      }
      var event=InboxIntegrationTest.submission("WORKFLOW","fixture:alice");
      event.remove(key);
      assertEquals(400,assertThrows(InboxException.class,() -> service.workflowSubmission(event),key).status);
    });
    verifyNoInteractions(repository);
  }
}
