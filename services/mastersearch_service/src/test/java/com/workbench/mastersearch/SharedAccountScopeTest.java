package com.workbench.mastersearch;

import static org.junit.jupiter.api.Assertions.*;

import com.workbench.shared.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class SharedAccountScopeTest {
  @Test
  void masterSearchUsesTheClientListScopeWithParameterizedCriteria() {
    var selection = SearchRepository.selection(Json.map(
        "criteria", List.of(
            Json.map("column", "accountGroupCode", "matchType", "EXACT", "value", "BDQTY"),
            Json.map("column", "accountStatus", "matchType", "EXACT", "value", "CLOSED")),
        "combinator", "OR", "resultColumns", List.of("accountNumber"), "sortColumn", "accountNumber"));
    assertEquals(Resources.text("sql/clientdata-eligible.sql")
        + " and (upper(cast(a.account_group_code as varchar)) = upper($1)"
        + " OR upper(cast(a.account_status as varchar)) = upper($2))", selection.where());
    assertEquals(List.of("BDQTY", "CLOSED"), selection.values());
    assertEquals(List.of("accountNumber"), selection.columns());
  }
}
