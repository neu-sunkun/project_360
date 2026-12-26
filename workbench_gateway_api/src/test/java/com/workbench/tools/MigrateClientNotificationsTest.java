package com.workbench.tools;
import com.workbench.configuration.Database;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class MigrateClientNotificationsTest {
  @Test void scopedModeKeepsCommonGateWithoutConnectingToPdpa(){
    var db=mock(Database.class);MigrateClientNotifications.migrate(db,true);
    verify(db).transaction(eq("notifications"),eq(false),any());
    verify(db).query("exports","select id from export_jobs limit 0");
    verify(db,never()).update(eq("exports"),anyString());
    verify(db,never()).query(eq("pdpa"),anyString());
    assertTrue(MigrateClientNotifications.workflowCasesOnly(new String[]{"--workflow-cases-only"}));
  }
  @Test void defaultDoesNotConnectToPdpaAndUnknownModesFailClosed(){
    assertFalse(MigrateClientNotifications.workflowCasesOnly(new String[0]));
    assertThrows(IllegalArgumentException.class,()->MigrateClientNotifications.workflowCasesOnly(new String[]{"--skip-all"}));
    var db=mock(Database.class);
    MigrateClientNotifications.migrate(db,false);
    verify(db,never()).query(eq("pdpa"),anyString());
  }
  @Test void scopedModeCannotSkipAFailedCommonExportGate(){
    var db=mock(Database.class);
    when(db.query("exports","select id from export_jobs limit 0"))
        .thenThrow(new IllegalStateException("Export queue unavailable"));
    assertThrows(IllegalStateException.class,()->MigrateClientNotifications.migrate(db,true));
    verify(db,never()).query(eq("pdpa"),anyString());
    verify(db,never()).update(eq("exports"),anyString());
  }
}
