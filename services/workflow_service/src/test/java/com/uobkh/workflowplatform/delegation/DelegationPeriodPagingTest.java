package com.uobkh.workflowplatform.delegation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import static com.uobkh.workflowplatform.delegation.DelegationModels.*;
import com.uobkh.workflowplatform.delegation.DelegationModels.Period;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Testcontainers(disabledWithoutDocker=true)
class DelegationPeriodPagingTest {
    @Container static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:18.6-alpine3.23");
    static final Instant NOW=Instant.parse("2026-10-23T04:00:00Z");
    JdbcTemplate jdbc;
    DelegationRepository repo;
    final PeriodFilter all=new PeriodFilter(null,null,null,null);
    @BeforeEach void setup(){
        jdbc=spy(new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword())));
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS application");
        jdbc.execute("DROP TABLE IF EXISTS application.delegation_rule,application.unavailable_period");
        jdbc.execute("CREATE TABLE application.unavailable_period(id uuid PRIMARY KEY,owner_id text,owner_name text,from_date date,to_date date,starts_at timestamptz,ends_at timestamptz,cancelled boolean,revision bigint,created_at timestamptz,updated_at timestamptz,all_day boolean)");
        jdbc.execute("CREATE INDEX ON application.unavailable_period(owner_id,starts_at,ends_at)");
        jdbc.execute("CREATE TABLE application.delegation_rule(id uuid,period_id uuid,owner_id text,delegate_id text,delegate_name text,group_id uuid,group_name text,country text,department text,retired boolean,revision bigint,department_override_actor text)");
        repo=new DelegationRepository(jdbc,new ObjectMapper(),Clock.fixed(NOW,ZoneOffset.UTC),mock(DelegationExecutionContext.class),mock(ApplicationEventPublisher.class),mock(TaskService.class));
    }
    UUID add(String owner,String name,String status){
        Instant from=NOW.minusSeconds(3600),to=NOW.plusSeconds(3600);
        if(status.equals("ENDED")){from=NOW.minusSeconds(7200);to=NOW;}
        if(status.equals("SCHEDULED")){from=NOW.plusSeconds(3600);to=NOW.plusSeconds(7200);}
        return add(owner,name,from,to,status.equals("CANCELLED"));
    }
    UUID add(String owner,String name,Instant from,Instant to,boolean cancelled){
        UUID id=UUID.randomUUID();
        jdbc.update("INSERT INTO application.unavailable_period VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",id,owner,name,
                from.atZone(ZONE).toLocalDate(),to.minusNanos(1).atZone(ZONE).toLocalDate(),Timestamp.from(from),Timestamp.from(to),cancelled,1,Timestamp.from(NOW),Timestamp.from(NOW),false);
        return id;
    }
    @Test void sortsTheWholeResultBeforePagingAndBatchesAllPageCovers(){
        for(String status:List.of("CANCELLED","ENDED","SCHEDULED","ACTIVE"))for(int i=29;i>=0;i--){
            UUID id=add("other","Person %02d".formatted(i),status);
            jdbc.update("INSERT INTO application.delegation_rule VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),id,"other","cover","Fixture Cover",UUID.randomUUID(),"Fixture Group","Singapore","Fixture Department",false,1,null);
        }
        clearInvocations(jdbc);
        long started=System.nanoTime();
        var page=repo.departmentPeriods(Set.of("other"),all,0,25);
        verify(jdbc,times(1)).queryForObject(anyString(),eq(Long.class),any(Object[].class));
        verify(jdbc,times(2)).query(anyString(),org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<Period>>any(),any(Object[].class));
        assertThat(page.totalElements()).isEqualTo(120);assertThat(page.items()).hasSize(25);
        assertThat(page.items()).allSatisfy(p->{assertThat(p.status()).isEqualTo("ACTIVE");assertThat(p.covers()).hasSize(1);});
        assertThat(page.items()).extracting(Period::ownerName).containsExactlyElementsOf(java.util.stream.IntStream.range(0,25).mapToObj(i->"Person %02d".formatted(i)).toList());
        var next=repo.departmentPeriods(Set.of("other"),all,1,25);
        assertThat(next.items().subList(0,5)).allSatisfy(p->assertThat(p.status()).isEqualTo("ACTIVE"));
        assertThat(next.items().subList(5,25)).allSatisfy(p->assertThat(p.status()).isEqualTo("SCHEDULED"));
        assertThat(repo.periods("other",all,4,25).items().getLast().status()).isEqualTo("CANCELLED");
        System.out.println("Synthetic 120-period page: 3 database reads, "+((System.nanoTime()-started)/1_000_000)+"ms including subsequent page checks");
    }
    @Test void scopesBeforeCountAndFiltersOverlappingSingaporeDatesAndLiteralNames(){
        add("foreign","Aaron","ACTIVE");add("self","Abel","ACTIVE");
        add("allowed","Zoe","ACTIVE");add("allowed","alice","ENDED");add("allowed","50%_Person","CANCELLED");
        var page=repo.departmentPeriods(Set.of("allowed"),all,0,25);
        assertThat(page.totalElements()).isEqualTo(3);assertThat(page.items()).extracting(Period::ownerId).containsOnly("allowed");
        assertThat(repo.departmentPeriods(Set.of("allowed"),new PeriodFilter(null,null,"CANCELLED","%_"),0,25).items()).extracting(Period::ownerName).containsExactly("50%_Person");
        assertThat(repo.periods("self",0,25).totalElements()).isOne();
        Instant midnight=LocalDate.of(2026,10,24).atStartOfDay(ZONE).toInstant();
        add("boundary","Ends at start",midnight.minusSeconds(3600),midnight,false);
        add("boundary","Spans date",midnight.minusSeconds(3600),midnight.plusSeconds(3600),false);
        add("boundary","Starts after date",midnight.plusSeconds(86400),midnight.plusSeconds(90000),false);
        var day=new PeriodFilter(LocalDate.of(2026,10,24),LocalDate.of(2026,10,24),null,null);
        assertThat(repo.departmentPeriods(Set.of("boundary"),day,0,25).items()).extracting(Period::ownerName).containsExactly("Spans date");
    }
    @Test void emptyDepartmentDoesNotReadUnscopedRecords(){
        add("foreign","Fixture foreign","ACTIVE");clearInvocations(jdbc);
        assertThat(repo.departmentPeriods(Set.of(),all,0,25).totalElements()).isZero();verifyNoInteractions(jdbc);
    }
}
