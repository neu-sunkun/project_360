package com.workbench.export;

import com.workbench.shared.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.*;
import org.apache.poi.xssf.usermodel.XSSFColor;

/** Presentation only. CDB owns the data, descriptions, native links and snapshot cutoff. */
final class CdbWorkbook implements AutoCloseable {
  final SXSSFWorkbook book=new SXSSFWorkbook(100);
  final SXSSFSheet accounts,fields;
  final CellStyle title,subtitle,header,plain,band,date,dateBand,integer,integerBand;
  final BooleanSupplier cancelled;
  long accountCount,eventCount,fieldCount;
  private static final String[] ACCOUNT_HEADERS={"Account number","Account type","Saved changes","Audit events",
      "First change (GMT+8)","Latest change (GMT+8)","Updated by"};
  private static final String[] FIELD_HEADERS={"Change #","Account number","What changed","Field","Before","After","Audit reference",
      "Changed at (GMT+8)","Event","Updated by","Audit note","Operation reference","Legacy created (unconverted)","Legacy updated (unconverted)"};
  static final Map<String,String> TYPES=Map.of("individual","Individual","joint","Joint","corporate","Corporate","third-party","Third Party","estate-trustee","Estate & Trustee","da-sub","DA Sub Account");
  CdbWorkbook(Map<String,Object> spec,BooleanSupplier cancelled){
    this.cancelled=cancelled;book.setCompressTempFiles(true);
    title=style("1A3A5C","FFFFFF",true,18);subtitle=style("FFFFFF","526477",false,10);header=style("1A3A5C","FFFFFF",true,11);plain=style("FFFFFF","1A3A5C",false,11);band=style("F1F7F7","1A3A5C",false,11);
    for(var body:List.of(plain,band)){body.setBorderBottom(BorderStyle.THIN);body.setBottomBorderColor(IndexedColors.GREY_25_PERCENT.getIndex());}
    date=copy(plain,"dd mmm yyyy, hh:mm");dateBand=copy(band,"dd mmm yyyy, hh:mm");integer=copy(plain,"0");integerBand=copy(band,"0");
    String scope=TYPES.getOrDefault(Json.text(spec.get("type")),"CDB")+" | "+Json.text(spec.get("event"))+" | "+Json.text(spec.get("subject"))+" | "+Json.text(spec.get("from"))+" to "+Json.text(spec.get("to"))+" | All times GMT+8";
    accounts=sheet("Accounts","CDB account summary",scope,ACCOUNT_HEADERS,new int[]{20,24,18,16,27,27,32});
    fields=sheet("Field changes","CDB before and after values",scope,FIELD_HEADERS,
        new int[]{13,20,65,32,55,55,42,27,20,28,55,42,28,28});
    book.setActiveSheet(0);
  }
  CellStyle style(String fill,String color,boolean bold,int size){var s=(org.apache.poi.xssf.usermodel.XSSFCellStyle)book.createCellStyle();var font=(org.apache.poi.xssf.usermodel.XSSFFont)book.createFont();font.setFontName("Calibri");font.setFontHeightInPoints((short)size);font.setBold(bold);font.setColor(new XSSFColor(java.util.HexFormat.of().parseHex(color),null));s.setFont(font);s.setFillForegroundColor(new XSSFColor(java.util.HexFormat.of().parseHex(fill),null));s.setFillPattern(FillPatternType.SOLID_FOREGROUND);s.setVerticalAlignment(VerticalAlignment.TOP);s.setWrapText(true);return s;}
  CellStyle copy(CellStyle original,String format){var s=book.createCellStyle();s.cloneStyleFrom(original);s.setDataFormat(book.createDataFormat().getFormat(format));return s;}
  SXSSFSheet sheet(String name,String caption,String scope,String[] labels,int[] widths){
    var s=book.createSheet(name);s.setDisplayGridlines(false);s.createFreezePane(2,4);s.setRepeatingRows(new CellRangeAddress(3,3,-1,-1));
    for(int n=0;n<widths.length;n++)s.setColumnWidth(n,widths[n]*256);
    var t=s.createRow(0);t.setHeightInPoints(32);cell(t,0,caption,title);s.addMergedRegion(new CellRangeAddress(0,0,0,labels.length-1));
    var meta=s.createRow(1);meta.setHeightInPoints(32);cell(meta,0,scope,subtitle);s.addMergedRegion(new CellRangeAddress(1,1,0,labels.length-1));
    var h=s.createRow(3);h.setHeightInPoints(32);for(int n=0;n<labels.length;n++)cell(h,n,labels[n],header);
    s.setFitToPage(true);s.getPrintSetup().setLandscape(true);s.getPrintSetup().setFitWidth((short)1);s.getPrintSetup().setFitHeight((short)0);return s;
  }
  static String text(Object value){return value==null?"":Json.text(value);}
  void cell(Row row,int column,Object value,CellStyle style){
    var c=row.createCell(column);c.setCellStyle(style);
    if(value instanceof Number n)c.setCellValue(n.doubleValue());
    else {String v=text(value);if(v.length()>32767)throw new IllegalStateException("Export cell text limit exceeded");c.setCellValue(v);if(row.getRowNum()>=4){double width=Math.max(1,row.getSheet().getColumnWidth(column)/256.0*0.9);int lines=0;for(String line:v.split("\n",-1))lines+=Math.max(1,(int)Math.ceil(line.length()/width));row.setHeightInPoints(Math.max(row.getHeightInPoints(),Math.min(409,lines*14+10)));}}
  }
  Row row(SXSSFSheet sheet,long index){if(cancelled.getAsBoolean())throw new IllegalStateException("Export interrupted");if(index+4>=1_048_576)throw new IllegalStateException("Export worksheet row limit exceeded");var r=sheet.createRow((int)index+4);r.setHeightInPoints(28);return r;}
  void date(Row row,int column,Object value,boolean alternate){var c=row.createCell(column);c.setCellStyle(alternate?dateBand:date);if(value!=null&&!text(value).isBlank()){OffsetDateTime at;try{at=OffsetDateTime.parse(text(value));}catch(java.time.format.DateTimeParseException old){at=OffsetDateTime.parse(text(value),java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss XXX"));}c.setCellValue(at.atZoneSameInstant(ZoneId.of("Asia/Singapore")).toLocalDateTime());}}
  static Object required(Map<String,Object> row,String key){Object value=row.get(key);if(value==null)throw new IllegalStateException("CDB structured report data is unavailable");return value;}
  void account(Map<String,Object> account){
    var events=Json.objects(required(account,"auditEvents"));if(events.size()!=((Number)required(account,"eventCount")).intValue())throw new IllegalStateException("Incomplete CDB audit details");
    boolean alternate=accountCount%2==1;var s=alternate?band:plain;var r=row(accounts,accountCount++);String number=text(account.get("accountNumber"));
    cell(r,0,number,s);cell(r,1,TYPES.getOrDefault(text(account.get("accountType")),text(account.get("accountType"))),s);cell(r,2,account.get("operationCount"),alternate?integerBand:integer);cell(r,3,events.size(),alternate?integerBand:integer);date(r,4,account.get("firstOccurredAt"),alternate);date(r,5,account.get("lastOccurredAt"),alternate);cell(r,6,account.get("actors"),s);
    if(!events.isEmpty()){var link=book.getCreationHelper().createHyperlink(HyperlinkType.DOCUMENT);link.setAddress("'Field changes'!A"+(fieldCount+5));r.getCell(0).setHyperlink(link);}
    for(var event:events){
      long sequence=++eventCount;
      var values=Json.objects(event.get("fields"));
      if(values.isEmpty())writeField(number,event,sequence,Map.of(),alternate);
      else for(var value:values)writeField(number,event,sequence,value,alternate);
    }
  }
  private void writeField(String number,Map<String,Object> event,long sequence,Map<String,Object> value,boolean alternate){
    var style=alternate?band:plain;
    var row=row(fields,fieldCount++);
    cell(row,0,sequence,alternate?integerBand:integer);
    cell(row,1,number,style);
    cell(row,2,event.get("title"),style);
    cell(row,3,value.get("label"),style);
    cell(row,4,value.get("before"),style);
    cell(row,5,value.get("after"),style);
    cell(row,6,event.get("id"),style);
    date(row,7,event.get("occurredAt"),alternate);
    cell(row,8,text(event.get("action")).replace('_',' '),style);
    cell(row,9,event.get("actor"),style);
    cell(row,10,event.get("reason"),style);
    cell(row,11,event.get("operationId"),style);
    cell(row,12,event.get("sourceCreatedAt"),style);
    cell(row,13,event.get("sourceUpdatedAt"),style);
  }
  void write(Path path,long maxBytes)throws IOException{
    accounts.setAutoFilter(new CellRangeAddress(3,(int)accountCount+3,0,ACCOUNT_HEADERS.length-1));
    fields.setAutoFilter(new CellRangeAddress(3,(int)fieldCount+3,0,FIELD_HEADERS.length-1));
    try(var stream=Files.newOutputStream(path,StandardOpenOption.CREATE_NEW);var limited=new OutputStream(){long size;public void write(int value)throws IOException{check(1);stream.write(value);}public void write(byte[] b,int offset,int count)throws IOException{check(count);stream.write(b,offset,count);}void check(int count){if(cancelled.getAsBoolean())throw new IllegalStateException("Export interrupted");if((size+=count)>maxBytes)throw new IllegalStateException("Export file-size limit exceeded");}}){book.write(limited);}
  }
  @Override public void close()throws IOException{try{for(var sheet:List.of(accounts,fields))sheet.flushRows();}finally{book.close();}}
}
