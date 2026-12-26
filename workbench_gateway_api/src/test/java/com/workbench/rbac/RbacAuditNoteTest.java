package com.workbench.rbac;

import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class RbacAuditNoteTest {
  @Test void notesAreTrimmedAndLegacyNamesRemainCompatible() {
    for(String key:List.of("auditNote","remarks","reason"))
      assertEquals("Access review",RbacService.auditNote(Json.map(key,"  Access review \n")));
    assertEquals("a".repeat(500),RbacService.auditNote(Json.map("auditNote","a".repeat(500))));
  }
  @Test void missingBlankMalformedAndOversizedNotesAreRejected() {
    var invalid=new ArrayList<Map<String,Object>>();
    invalid.add(Json.map());
    for(String key:List.of("auditNote","remarks","reason"))
      for(Object value:Arrays.asList(null,""," \t\r\n ",123,true,"a".repeat(501),"invalid\0note"))
        invalid.add(Json.map(key,value));
    invalid.add(Json.map("auditNote"," ","remarks","Must not bypass an empty primary field"));
    for(var body:invalid) {
      var error=assertThrows(ApiException.class,()->RbacService.auditNote(body));
      assertEquals(400,error.status);
      assertTrue(error.getMessage().contains("Audit Note"));
    }
  }
}
