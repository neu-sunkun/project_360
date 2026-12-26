package com.workbench.export;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.shared.*;
import java.nio.file.*;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CdbWorkbookTest {
 @TempDir Path output;
 static Map<String,Object> account(){
  var field=Json.map("label","Risk type","before","Not recorded","after","Special Interest Person (SIP)");
  var event=Json.map("id","native-audit","operationId","native-operation","occurredAt","2026-01-01T00:00:00Z","action","CREATE","title","Added AML/CFT risk: Special Interest Person · Account","actor","Synthetic reviewer","reason","Unicode → preserved","fields",List.of(field));
  return Json.map("accountNumber","0001123","accountType","individual","operationCount",1,"eventCount",1,"firstOccurredAt","2026-01-01 08:00:00 +08:00","lastOccurredAt","2026-01-01T00:00:00Z","actors","=SUM(1)","auditEvents",List.of(event));
 }
 @Test void allAccountTypesUseTwoSheetsAndKeepAuditDetailsAndLinks()throws Exception{
  for(String type:List.of("individual","joint","corporate","third-party","estate-trustee","da-sub")){
   var file=output.resolve(type+".xlsx");
   var first=account();
   first.put("accountType",type);
   var firstEvent=Json.objects(first.get("auditEvents")).getFirst();
   firstEvent.put("fields",List.of(Json.objects(firstEvent.get("fields")).getFirst(),
       Json.map("label","Remarks","before","Existing → note","after","Updated → note")));
   var second=account();
   second.put("accountType",type);
   second.put("accountNumber","0001124");
   var noFields=Json.objects(second.get("auditEvents")).getFirst();
   noFields.put("id","audit-without-field-delta");
   noFields.put("fields",List.of());
   noFields.put("sourceCreatedAt","2020-12-03T10:30:00");
   try(var report=new CdbWorkbook(Json.map("type",type,"event","created","subject","all","from","2026-01-01","to","2026-01-31"),()->false)){
    report.account(first);
    report.account(second);
    report.write(file,1_000_000);
   }
   try(var book=new XSSFWorkbook(file.toFile())){
    assertEquals(2,book.getNumberOfSheets());
    assertEquals("Accounts",book.getSheetName(0));
    assertEquals("Field changes",book.getSheetName(1));
    var accounts=book.getSheetAt(0);
    var fields=book.getSheetAt(1);
    var summary=accounts.getRow(4);
    assertEquals("0001123",summary.getCell(0).getStringCellValue());
    assertEquals(CellType.STRING,summary.getCell(6).getCellType());
    assertEquals("=SUM(1)",summary.getCell(6).getStringCellValue());
    assertEquals(1,summary.getCell(3).getNumericCellValue());
    assertTrue(DateUtil.isCellDateFormatted(summary.getCell(4)));
    assertEquals(8,summary.getCell(4).getLocalDateTimeCellValue().getHour());
    assertEquals("'Field changes'!A5",summary.getCell(0).getHyperlink().getAddress());
    assertEquals("'Field changes'!A7",accounts.getRow(5).getCell(0).getHyperlink().getAddress());
    var field=fields.getRow(4);
    assertEquals("Not recorded",field.getCell(4).getStringCellValue());
    assertEquals("Special Interest Person (SIP)",field.getCell(5).getStringCellValue());
    assertEquals("native-audit",field.getCell(6).getStringCellValue());
    assertEquals(8,field.getCell(7).getLocalDateTimeCellValue().getHour());
    assertEquals("Unicode → preserved",field.getCell(10).getStringCellValue());
    assertEquals("native-operation",field.getCell(11).getStringCellValue());
    assertEquals("Updated → note",fields.getRow(5).getCell(5).getStringCellValue());
    assertEquals(1,fields.getRow(5).getCell(0).getNumericCellValue());
    var eventOnly=fields.getRow(6);
    assertEquals("0001124",eventOnly.getCell(1).getStringCellValue());
    assertEquals("",eventOnly.getCell(3).getStringCellValue());
    assertEquals("audit-without-field-delta",eventOnly.getCell(6).getStringCellValue());
    assertEquals("2020-12-03T10:30:00",eventOnly.getCell(12).getStringCellValue());
    assertEquals(4,accounts.getPaneInformation().getHorizontalSplitPosition());
    assertTrue(accounts.getCTWorksheet().isSetAutoFilter());
    assertEquals("A4:N7",fields.getCTWorksheet().getAutoFilter().getRef());
    assertEquals(20*256,accounts.getColumnWidth(0));
    assertTrue(field.getCell(5).getCellStyle().getWrapText());
   }
  }
 }
 @Test void filterRangeStillIncludesTheHeadersAfterRowsAreFlushed()throws Exception{
  var file=output.resolve("streamed.xlsx");
  try(var report=new CdbWorkbook(Map.of(),()->false)){
   for(int i=0;i<105;i++)report.account(account());
   report.write(file,1_000_000);
  }
  try(var book=new XSSFWorkbook(file.toFile())){
   assertEquals("A4:G109",book.getSheet("Accounts").getCTWorksheet().getAutoFilter().getRef());
   assertEquals("A4:N109",book.getSheet("Field changes").getCTWorksheet().getAutoFilter().getRef());
   assertEquals("'Field changes'!A109",book.getSheet("Accounts").getRow(108).getCell(0).getHyperlink().getAddress());
  }
 }
 @Test void incompleteDescriptionsAndOversizedValuesFailInsteadOfDroppingData()throws Exception{
  try(var report=new CdbWorkbook(Map.of(),()->false)){var incomplete=account();incomplete.put("eventCount",2);assertThrows(IllegalStateException.class,()->report.account(incomplete));}
  try(var report=new CdbWorkbook(Map.of(),()->false)){var huge=account();huge.put("actors","x".repeat(32768));assertThrows(IllegalStateException.class,()->report.account(huge));}
 }
}
