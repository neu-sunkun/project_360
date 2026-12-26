package com.workbench.security;

import com.workbench.shared.*;
import java.io.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KubernetesWorkloadsTest {
  @TempDir Path directory;
  @Test @SuppressWarnings("unchecked") void tokenReviewChecksAudiencePodBindingAndRereadsReviewerToken()throws Exception {
    var token=directory.resolve("reviewer-token");Files.writeString(token,"reviewer-one");
    var env=new Env(new MockEnvironment().withProperty("SERVICE_KUBERNETES_API","https://cluster.invalid")
        .withProperty("SERVICE_WORKLOAD_AUDIENCE","exchange-fixture").withProperty("SERVICE_KUBERNETES_TOKEN_FILE",token.toString()));
    var client=mock(HttpClient.class);var response=mock(HttpResponse.class);
    when(response.statusCode()).thenReturn(201);
    var subject="system:serviceaccount:dev:case-api";
    var good=Json.map("status",Json.map("authenticated",true,"audiences",List.of("exchange-fixture"),"user",Json.map("username",subject,"extra",Map.of("authentication.kubernetes.io/pod-uid",List.of("pod-fixture")))));
    when(response.body()).thenAnswer(invocation->new ByteArrayInputStream(Json.encode(good).getBytes()));
    when(client.send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class))).thenReturn(response);
    var workloads=new KubernetesWorkloads(env,client);
    assertEquals(subject,workloads.review("workload-fixture").subject());
    Files.writeString(token,"reviewer-two");workloads.review("workload-fixture");
    var requests=org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
    verify(client,times(2)).send(requests.capture(),any(HttpResponse.BodyHandler.class));
    assertEquals("Bearer reviewer-one",requests.getAllValues().getFirst().headers().firstValue("Authorization").orElseThrow());
    assertEquals("Bearer reviewer-two",requests.getAllValues().getLast().headers().firstValue("Authorization").orElseThrow());
    for(var invalid:List.of(Json.map("status",Json.map("authenticated",false)),
        Json.map("status",Json.map("authenticated",true,"audiences",List.of("wrong"),"user",Json.map("username",subject))),
        Json.map("status",Json.map("authenticated",true,"audiences",List.of("exchange-fixture"),"user",Json.map("username",subject))))) {
      when(response.body()).thenAnswer(invocation->new ByteArrayInputStream(Json.encode(invalid).getBytes()));
      assertThrows(ApiException.class,()->workloads.review("workload-fixture"));
    }
    when(response.statusCode()).thenReturn(403);
    assertEquals(503,assertThrows(ApiException.class,()->workloads.review("workload-fixture")).status);
    assertThrows(ApiException.class,()->workloads.review(""));
  }
}
