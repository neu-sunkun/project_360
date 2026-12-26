package com.uobkh.caseapi.live;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.caseapi.access.CaseAccess;
import com.uobkh.caseapi.casehandling.*;
import com.uobkh.caseapi.common.ApiException;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="RECOVERY_PROBE_DB_URL",matches=".*recovery_probe.*")
class CaseBrowseSnapshotPostgresTest {
    CaseRecoveryPostgresTest f;CaseAccess access;CaseBrowseSnapshots snapshots;CaseSnapshotSessions sessions;
    final String sessionId="33333333-3333-4333-8333-333333333333";
    @BeforeEach void setup(){f=new CaseRecoveryPostgresTest();f.setup();access=mock(CaseAccess.class);when(access.scope()).thenReturn(new CaseAccess.Scope("owner",true,Set.of()));sessions=mock(CaseSnapshotSessions.class);when(sessions.current(anyString())).thenReturn(new CaseSnapshotSessions.Session(sessionId,f.now.plus(Duration.ofHours(10))));when(sessions.valid(anyString(),anyString())).thenReturn(true);snapshots=store(f.now);}
    CaseBrowseSnapshots store(Instant time){return new CaseBrowseSnapshots(f.db,f.tx,access,f.changes,new ObjectMapper().findAndRegisterModules(),Clock.fixed(time,ZoneOffset.UTC),sessions);}
    UUID token(Map<String,Object> result){return UUID.fromString(result.get("snapshotToken").toString());}
    @SuppressWarnings("unchecked") List<CaseDtos.CaseResponse> rows(Map<String,Object> result){return (List<CaseDtos.CaseResponse>)result.get("items");}
    @Test void pagesKeepMembershipOrderCountAndStatusUntilANewSnapshotIsRequested(){
        var initial=snapshots.page(0,1,"",null,null,null);UUID id=token(initial);
        var second=snapshots.page(1,1,"",null,null,id);long oldId=rows(second).getFirst().id();
        f.db.update("UPDATE business_case SET status='CANCELLED' WHERE id=?",oldId);
        long type=f.db.queryForObject("SELECT request_type_id FROM business_case WHERE id=?",Long.class,f.id);
        long scheme=f.db.queryForObject("SELECT numbering_scheme_id FROM business_case WHERE id=?",Long.class,f.id);
        f.seed(type,scheme,"owner",3);
        var same=snapshots.page(1,1,"",null,null,id);
        assertThat(same.get("totalElements")).isEqualTo(2L);assertThat(rows(same)).isEqualTo(rows(second));
        assertThat(rows(snapshots.page(0,2,"",null,null,id))).hasSize(2);
        var refreshed=snapshots.page(0,1,"",null,null,null);assertThat(refreshed.get("totalElements")).isEqualTo(3L);assertThat(token(refreshed)).isNotEqualTo(id);
    }
    @Test void filtersAreBoundToTokenAndLiveFilterChangesDoNotChangeSnapshotMembership(){
        var date=LocalDate.of(2026,10,23);var initial=snapshots.page(0,25,"IN_PROGRESS",date,date,null);UUID id=token(initial);
        f.db.update("UPDATE business_case SET status='COMPLETED'");
        assertThat(rows(snapshots.page(0,25,"IN_PROGRESS",date,date,id))).hasSize(2);
        assertThatThrownBy(()->snapshots.page(0,25,"COMPLETED",null,null,id)).isInstanceOf(ApiException.class);
        assertThat(rows(snapshots.page(0,25,"IN_PROGRESS",null,null,null))).isEmpty();
    }
    @Test void ownerIsolationAndCurrentScopeApplyBeforeCountsAndPaging(){
        var initial=snapshots.page(0,25,"",null,null,null);UUID id=token(initial);
        when(access.scope()).thenReturn(new CaseAccess.Scope("stranger",true,Set.of()));
        assertThatThrownBy(()->snapshots.page(0,25,"",null,null,id)).isInstanceOf(ApiException.class);
        when(access.scope()).thenReturn(new CaseAccess.Scope("owner",false,Set.of()));
        var restricted=snapshots.page(0,25,"",null,null,id);assertThat(restricted.get("totalElements")).isEqualTo(1L);assertThat(rows(restricted).getFirst().id()).isEqualTo(f.id);
    }
    @Test void expiryRequiresExplicitRefreshAndCleanupRemovesOnlyExpiredSnapshots(){
        var initial=snapshots.page(0,25,"",null,null,null);UUID id=token(initial);
        assertThatThrownBy(()->store(f.now.plus(Duration.ofHours(9))).page(1,25,"",null,null,id)).isInstanceOf(ApiException.class);
        store(f.now.plus(Duration.ofHours(9))).cleanup();assertThat(f.count("case_browse_snapshot")).isZero();assertThat(f.count("case_browse_snapshot_row")).isZero();
        assertThat(f.count("business_case")).isEqualTo(2);
    }
    @Test void snapshotsExcludeCasePayloadsAndCreationIsBoundedPerActor(){
        f.db.update("UPDATE business_case SET payload='{\"private\":\"secret\"}'::jsonb");
        for(int i=0;i<8;i++)snapshots.page(0,25,"",null,null,null);
        assertThat(f.count("case_browse_snapshot")).isEqualTo(6);
        var last=snapshots.page(0,25,"",null,null,null);assertThat(rows(last)).allSatisfy(row->assertThat(row.payload()).isEmpty());
    }
    @Test void concurrentReplicasKeepTheSameActorQuota() throws Exception {
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var work=new ArrayList<java.util.concurrent.Callable<Object>>();
            for(int i=0;i<10;i++)work.add(()->store(f.now).page(0,25,"",null,null,null));
            for(var result:executor.invokeAll(work))result.get();
        }
        assertThat(f.count("case_browse_snapshot")).isEqualTo(6);
    }
    @Test void sessionRevocationRemovesSnapshotsAndAnotherSessionCannotReuseThem(){
        UUID id=token(snapshots.page(0,25,"",null,null,null));
        when(sessions.current("owner")).thenReturn(new CaseSnapshotSessions.Session("44444444-4444-4444-8444-444444444444",f.now.plusSeconds(600)));
        assertThatThrownBy(()->snapshots.page(0,25,"",null,null,id)).isInstanceOf(ApiException.class);
        when(sessions.valid("owner",sessionId)).thenReturn(false);store(f.now.plusSeconds(61)).cleanup();
        assertThat(f.count("case_browse_snapshot")).isZero();assertThat(f.count("case_browse_snapshot_row")).isZero();
    }
}
