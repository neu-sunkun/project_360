package com.uobkh.workflowplatform.caseinteraction;

import com.uobkh.workflowplatform.internalactivity.CaseStatusClient;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CaseParticipantDispatcherTest {
    @Test void incompatibleApiKeepsTheIntentPendingAndMissingHistoryIsCountedOnDelivery() {
        var outbox=mock(CaseInteractionOutbox.class);
        var projection=mock(CaseParticipantProjection.class);
        var client=mock(CaseStatusClient.class);
        var message=new CaseInteractionOutbox.ParticipantMessage(UUID.randomUUID(),"task",4,7,123,"root",UUID.randomUUID());
        var snapshot=new CaseParticipantProjection.Snapshot("root","task",4,true,false,false,List.of());
        when(outbox.claimParticipants(32)).thenReturn(List.of(message));
        when(client.supportsParticipants()).thenReturn(true);
        when(projection.read(123,"root","task")).thenReturn(snapshot);
        doThrow(new HttpClientErrorException(HttpStatus.BAD_REQUEST)).doNothing().when(client).updateParticipants(123,snapshot);
        when(outbox.settle(message,"DELIVERED",null)).thenReturn(true);
        var metrics=new SimpleMeterRegistry();
        var dispatcher=new CaseParticipantDispatcher(outbox,projection,client,metrics);
        dispatcher.dispatchPending();
        verify(client).recheckParticipantProtocol();
        verify(outbox).deferForProtocol(message);
        verify(outbox,never()).settle(eq(message),eq("SKIPPED"),anyString());
        dispatcher.dispatchPending();
        assertThat(metrics.counter("case.participant.ended.without.history").count()).isEqualTo(1);
    }

    @Test void poisonStopsButTransientFailuresKeepRetrying() {
        var outbox=mock(CaseInteractionOutbox.class);
        var projection=mock(CaseParticipantProjection.class);
        var client=mock(CaseStatusClient.class);
        var message=new CaseInteractionOutbox.ParticipantMessage(UUID.randomUUID(),"task",4,7,123,"root",UUID.randomUUID());
        when(outbox.claimParticipants(32)).thenReturn(List.of(message));
        when(client.supportsParticipants()).thenReturn(true);
        var snapshot=new CaseParticipantProjection.Snapshot("root","task",4,false,false,false,List.of());
        when(projection.read(123,"root","task")).thenReturn(snapshot);
        doThrow(new HttpClientErrorException(HttpStatus.CONFLICT),new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE))
                .when(client).updateParticipants(123,snapshot);
        when(outbox.settle(message,"SKIPPED","HTTP_409")).thenReturn(true);
        when(client.recheckParticipantProtocol()).thenReturn(true);
        var metrics=new SimpleMeterRegistry();
        var dispatcher=new CaseParticipantDispatcher(outbox,projection,client,metrics);
        dispatcher.dispatchPending();
        dispatcher.dispatchPending();
        verify(outbox).settle(message,"SKIPPED","HTTP_409");
        verify(outbox).settle(message,"PENDING","HTTP_503");
        assertThat(metrics.counter("case.participant.intents.skipped").count()).isEqualTo(1);
    }

    @Test void rechecksAtMostOnceWhenSeveralInvalidSnapshotsFailInTheSameTick() {
        var outbox=mock(CaseInteractionOutbox.class);
        var projection=mock(CaseParticipantProjection.class);
        var client=mock(CaseStatusClient.class);
        var snapshot=new CaseParticipantProjection.Snapshot("root","task",4,false,false,false,List.of());
        var first=new CaseInteractionOutbox.ParticipantMessage(UUID.randomUUID(),"task",4,0,123,"root",UUID.randomUUID());
        var second=new CaseInteractionOutbox.ParticipantMessage(UUID.randomUUID(),"other",4,0,123,"root",UUID.randomUUID());
        when(outbox.claimParticipants(32)).thenReturn(List.of(first,second));
        when(client.supportsParticipants()).thenReturn(true);
        when(client.recheckParticipantProtocol()).thenReturn(true);
        when(projection.read(eq(123L),eq("root"),anyString())).thenReturn(snapshot);
        doThrow(new HttpClientErrorException(HttpStatus.BAD_REQUEST)).when(client).updateParticipants(123,snapshot);
        new CaseParticipantDispatcher(outbox,projection,client,new SimpleMeterRegistry()).dispatchPending();
        verify(client).recheckParticipantProtocol();
        verify(outbox).settle(first,"PENDING","HTTP_400");
        verify(outbox).settle(second,"PENDING","HTTP_400");
    }

    @Test void defersDeliveryRejectedByAnOldReplicaEvenWhenProbeFindsANewReplica() {
        var outbox=mock(CaseInteractionOutbox.class);
        var projection=mock(CaseParticipantProjection.class);
        var client=mock(CaseStatusClient.class);
        var snapshot=new CaseParticipantProjection.Snapshot("root","task",4,false,false,false,List.of());
        var message=new CaseInteractionOutbox.ParticipantMessage(UUID.randomUUID(),"task",4,7,123,"root",UUID.randomUUID());
        when(outbox.claimParticipants(32)).thenReturn(List.of(message));
        when(client.supportsParticipants()).thenReturn(true);
        when(client.recheckParticipantProtocol()).thenReturn(true);
        when(projection.read(123,"root","task")).thenReturn(snapshot);
        doThrow(new HttpClientErrorException(HttpStatus.NOT_FOUND)).when(client).updateParticipants(123,snapshot);
        new CaseParticipantDispatcher(outbox,projection,client,new SimpleMeterRegistry()).dispatchPending();
        verify(client).recheckParticipantProtocol();
        verify(outbox).deferForProtocol(message);
        verify(outbox,never()).settle(eq(message),eq("SKIPPED"),anyString());
    }
}
