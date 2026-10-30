package com.syncstock.report.service;
import com.syncstock.report.client.InventoryReportClient;
import com.syncstock.report.dto.*;
import org.junit.jupiter.api.Test;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ReportServiceTest {
 @Test void totalsAndExportsUseCompleteDataRegardlessOfDisplayLimit() throws Exception {
  var client=mock(InventoryReportClient.class); var service=new ReportService(client);
  var date=LocalDateTime.of(2020,1,15,12,0);
  var rows=IntStream.rangeClosed(1,1201).mapToObj(i->TransactionReportItemDto.builder()
   .id(i).productId(1).productName("P").type("EXPORT").quantity(2)
   .unitPrice(BigDecimal.TEN).totalAmount(BigDecimal.valueOf(20)).date(date).build()).toList();
  when(client.getFilteredHistory(date.withDayOfMonth(1).toLocalDate().atStartOfDay(),
   LocalDateTime.of(2020,1,31,23,59,59,999999999),null)).thenReturn(rows);
  when(client.getFilteredHistory(date.withDayOfMonth(1).toLocalDate().atStartOfDay(),
   LocalDateTime.of(2020,1,31,23,59,59,999999999),"EXPORT")).thenReturn(rows);
  var report=service.getBusinessReport("2020-01-01","2020-01-31",10,1);
  assertEquals(1201,report.getTotalExportCount());
  assertEquals(0,BigDecimal.valueOf(24020).compareTo(report.getTotalRevenue()));
  assertEquals(1,service.getTransactions("2020-01-01","2020-01-31","OUT",1).size());
  String csv=new String(service.exportReport("2020-01-01","2020-01-31","outward","csv"),StandardCharsets.UTF_8);
  assertEquals(1202,csv.lines().count());
  assertEquals(report.getTotalRevenue(),csv.lines().skip(1).map(l->new BigDecimal(l.split(",")[6])).reduce(BigDecimal.ZERO,BigDecimal::add));
  try(var book=new XSSFWorkbook(new ByteArrayInputStream(service.exportReport("2020-01-01","2020-01-31","outward","xlsx")))) {
   var sheet=book.getSheetAt(0); assertEquals(1201,sheet.getLastRowNum());
   BigDecimal total=BigDecimal.ZERO;for(int i=1;i<=sheet.getLastRowNum();i++) total=total.add(new BigDecimal(sheet.getRow(i).getCell(6).getStringCellValue()));
   assertEquals(report.getTotalRevenue(),total);
  }
 }
 @Test void stockTotalsAndExportsIncludeMoreThanOnePage() throws Exception {
  var client=mock(InventoryReportClient.class);var service=new ReportService(client);
  var stock=IntStream.rangeClosed(1,151).mapToObj(i->StockReportItemDto.builder().id(i).name("P").stock(2).minStock(3).isLowStock(true).build()).toList();
  when(client.getStock()).thenReturn(stock);
  var report=service.getStockReport();assertEquals(151,report.getTotalProducts());assertEquals(302,report.getTotalStock());assertEquals(151,report.getLowStockCount());
  assertEquals(152,new String(service.exportReport(null,null,"inventory","csv"),StandardCharsets.UTF_8).lines().count());
  try(var book=new XSSFWorkbook(new ByteArrayInputStream(service.exportReport(null,null,"inventory","xlsx")))) {assertEquals(151,book.getSheetAt(0).getLastRowNum());}
 }
}
