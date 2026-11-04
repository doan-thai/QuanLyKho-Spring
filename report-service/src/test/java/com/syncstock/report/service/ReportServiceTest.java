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
 @Test void businessMetricsMeasureImportAndExportValuesRatherThanProfit() {
  var client = mock(InventoryReportClient.class);
  var service = new ReportService(client);
  var imported = TransactionReportItemDto.builder().productId(1).type("IMPORT")
   .quantity(100).unitPrice(new BigDecimal("10000")).build();
  var exported = TransactionReportItemDto.builder().productId(1).productName("P").type("EXPORT")
   .quantity(10).unitPrice(new BigDecimal("15000")).build();
  when(client.getFilteredHistory(null, null, null)).thenReturn(java.util.List.of(imported, exported));

  var report = service.getBusinessReport(null, null, 10);

  assertEquals(0, new BigDecimal("1000000").compareTo(report.getTotalCost()));
  assertEquals(0, new BigDecimal("150000").compareTo(report.getTotalRevenue()));
  assertEquals(0, new BigDecimal("-850000").compareTo(report.getGrossProfit()));
  assertEquals(1, report.getTotalImportCount());
  assertEquals(1, report.getTotalExportCount());
  assertEquals(100, report.getTotalQuantityImported());
  assertEquals(10, report.getTotalQuantityExported());
 }

 @Test void countsMeasureRowsAndTopIncludesNonSaleExports() {
  var client = mock(InventoryReportClient.class);
  var service = new ReportService(client);
  var first = TransactionReportItemDto.builder().productId(1).productName("P").type("EXPORT")
   .quantity(2).unitPrice(BigDecimal.TEN).note("Xuất theo phiếu 1 - Hủy hàng").build();
  var second = TransactionReportItemDto.builder().productId(1).productName("P").type("EXPORT")
   .quantity(3).totalAmount(new BigDecimal("45")).note("Xuất theo phiếu 1 - Hủy hàng").build();
  when(client.getFilteredHistory(null, null, null)).thenReturn(java.util.List.of(first, second));

  var report = service.getBusinessReport(null, null, 10);

  assertEquals(2, report.getTotalExportCount());
  assertEquals(5, report.getTotalQuantityExported());
  assertEquals(0, new BigDecimal("65").compareTo(report.getTotalRevenue()));
  assertEquals(0, new BigDecimal("65").compareTo(report.getGrossProfit()));
  assertEquals(1, report.getTopSellingProducts().size());
  assertEquals(5, report.getTopSellingProducts().getFirst().getQuantitySold());
 }
 @Test void totalsAndExportsUseCompleteDataRegardlessOfDisplayLimit() throws Exception {
  var client=mock(InventoryReportClient.class); var service=new ReportService(client);
  var date=LocalDateTime.of(2020,1,15,12,0);
  var rows=IntStream.rangeClosed(1,1201).mapToObj(i->TransactionReportItemDto.builder()
   .id(i).productId(1).productName("P").type("EXPORT").quantity(2)
   .unitPrice(BigDecimal.TEN).totalAmount(BigDecimal.valueOf(20)).date(date).build()).toList();
  when(client.getFilteredHistory(date.withDayOfMonth(1).toLocalDate().atStartOfDay(),
   LocalDateTime.of(2020,1,31,23,59,59,999999000),null)).thenReturn(rows);
  when(client.getFilteredHistory(date.withDayOfMonth(1).toLocalDate().atStartOfDay(),
   LocalDateTime.of(2020,1,31,23,59,59,999999000),"EXPORT")).thenReturn(rows);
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

 @Test void exportsAndBusinessReportCarrySkuWithoutReplacingInternalId() throws Exception {
  var client=mock(InventoryReportClient.class); var service=new ReportService(client);
  when(client.getStock()).thenReturn(java.util.List.of(StockReportItemDto.builder().id(42).sku("WH-007").name("Same").stock(2).minStock(1).build()));
  var tx=TransactionReportItemDto.builder().id(1).productId(42).sku("WH-007").productName("Same").type("EXPORT").quantity(1).unitPrice(BigDecimal.ONE).build();
  when(client.getFilteredHistory(null,null,"EXPORT")).thenReturn(java.util.List.of(tx));
  when(client.getFilteredHistory(null,null,null)).thenReturn(java.util.List.of(tx));
  assertEquals("WH-007",service.getBusinessReport(null,null,10).getTopSellingProducts().getFirst().getSku());
  assertEquals(42,service.getBusinessReport(null,null,10).getTopSellingProducts().getFirst().getProductId());
  for(String type: new String[]{"inventory","outward"}) {
   var csv=new String(service.exportReport(null,null,type,"csv"),StandardCharsets.UTF_8);
   assertTrue(csv.lines().findFirst().orElseThrow().endsWith(",SKU"));
   assertTrue(csv.lines().skip(1).findFirst().orElseThrow().endsWith(",WH-007"));
   try(var book=new XSSFWorkbook(new ByteArrayInputStream(service.exportReport(null,null,type,"xlsx")))) {
    var sheet=book.getSheetAt(0); int col=type.equals("inventory")?7:9;
    assertEquals("SKU",sheet.getRow(0).getCell(col).getStringCellValue());
    assertEquals("WH-007",sheet.getRow(1).getCell(col).getStringCellValue());
   }
  }
 }
}
