package com.uobkh.workflowplatform.live;
import java.time.Clock;
import org.flowable.engine.HistoryService;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class WorkflowChangeTransactionTest{
    @Test void rolledBackVotesCannotLeaveCommittedLiveChangeIntents()throws Exception{
        var source=new DriverManagerDataSource("jdbc:h2:mem:changes_"+java.util.UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");
        var db=new JdbcTemplate(source);db.execute("CREATE SCHEMA application");db.execute("CREATE TABLE application.delegation_rule(id UUID)");
        try(var connection=source.getConnection()){ScriptUtils.executeSqlScript(connection,new ClassPathResource("db/migration/V21__workflow_change_outbox_and_department_exception.sql"));}
        var broker=mock(WorkflowBroker.class);when(broker.enabled()).thenReturn(true);
        var changes=new WorkflowChanges(db,Clock.systemUTC(),mock(ApplicationEventPublisher.class),broker,mock(HistoryService.class));
        var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        tx.executeWithoutResult(status->{changes.capture("vote","process","actor",null);status.setRollbackOnly();});
        assertThat(db.queryForObject("SELECT count(*) FROM application.workflow_change_outbox",Long.class)).isZero();
        tx.executeWithoutResult(status->changes.capture("vote","process","actor",null));
        assertThat(db.queryForObject("SELECT count(*) FROM application.workflow_change_outbox WHERE delivered=FALSE",Long.class)).isEqualTo(1);
        verify(broker,never()).publish(any());
    }
}
