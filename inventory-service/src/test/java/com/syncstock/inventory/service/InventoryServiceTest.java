package com.syncstock.inventory.service;

import com.syncstock.inventory.dto.ExportRequest;
import com.syncstock.inventory.dto.ImportRequest;
import com.syncstock.inventory.dto.PagedResult;
import com.syncstock.inventory.dto.ReceiptResponse;
import com.syncstock.inventory.dto.StockItemRequest;
import com.syncstock.inventory.dto.StockItemResponse;
import com.syncstock.inventory.dto.StockTransactionResponse;
import com.syncstock.inventory.entity.ExportReceipt;
import com.syncstock.inventory.entity.ImportReceipt;
import com.syncstock.inventory.entity.Product;
import com.syncstock.inventory.entity.StockTransaction;
import com.syncstock.inventory.repository.ExportReceiptRepository;
import com.syncstock.inventory.repository.ImportReceiptRepository;
import com.syncstock.inventory.repository.ProductRepository;
import com.syncstock.inventory.repository.StockTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ImportReceiptRepository importReceiptRepository;

    @Mock
    private ExportReceiptRepository exportReceiptRepository;

    @Mock
    private StockTransactionRepository stockTransactionRepository;

    @Mock
    private ImportOutbox outbox;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Mock
    private com.syncstock.inventory.client.SupplierClient supplierClient;

    @InjectMocks
    private InventoryService inventoryService;

    private Product normalProduct;
    private Product lowStockProduct;

    @BeforeEach
    void setUp() {
        lenient().when(supplierClient.requireActive(1)).thenReturn(new com.syncstock.inventory.client.SupplierClient.Supplier(1, "Supplier", true));
        org.mockito.Mockito.lenient().doAnswer(invocation -> {
            com.syncstock.inventory.event.ImportCompletedEvent event = invocation.getArgument(0);
            inventoryService.handleImportCompletedEvent(event);
            return null;
        }).when(eventPublisher).publishEvent(any(com.syncstock.inventory.event.ImportCompletedEvent.class));
        normalProduct = Product.builder()
                .id(1).sku("DELL-1")
                .name("Laptop Dell XPS 15")
                .category("Điện tử")
                .unit("Cái")
                .stock(50)
                .minStock(10)
                .build();

        lowStockProduct = Product.builder()
                .id(2)
                .name("Nồi chiên không dầu")
                .category("Gia dụng")
                .unit("Cái")
                .stock(3)
                .minStock(5)
                .build();
    }

    @Test
    @DisplayName("getStockOverview: Phân trang và tính toán chính xác trường isLowStock (stock < minStock) kèm totalRecords")
    void getStockOverview_ShouldCalculateIsLowStock() {
        when(productRepository.findAllByOrderByIdAsc(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(normalProduct, lowStockProduct)));

        PagedResult<StockItemResponse> pagedResult = inventoryService.getStockOverview(1, 10);

        assertNotNull(pagedResult);
        assertEquals(2, pagedResult.getTotalRecords());
        assertEquals(1, pagedResult.getPageNumber());
        assertEquals(10, pagedResult.getPageSize());

        List<StockItemResponse> list = pagedResult.getData();
        assertEquals(2, list.size());
        assertEquals("DELL-1", list.get(0).getSku());
        assertFalse(list.get(0).isLowStock()); // 50 >= 10
        assertTrue(list.get(1).isLowStock());  // 3 < 5
    }

    @Test
    @DisplayName("getTransactionHistory: Truy vấn lịch sử giao dịch kết hợp thông tin sản phẩm và trả về PagedResult")
    void getTransactionHistory_ShouldReturnHistory() {
        StockTransactionResponse mockResp = new StockTransactionResponse(
                10,
                1,
                "DELL-1",
                "Laptop Dell XPS 15",
                5,
                BigDecimal.valueOf(15000000),
                BigDecimal.valueOf(75000000),
                1,
                "IMPORT",
                "IMPORT",
                LocalDateTime.now(),
                LocalDateTime.now(),
                "Nhập theo phiếu 1"
        );

        when(stockTransactionRepository.findTransactionHistoryPage(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(mockResp)));

        PagedResult<StockTransactionResponse> pagedResult = inventoryService.getTransactionHistory(1, 200);

        assertNotNull(pagedResult);
        assertEquals(1, pagedResult.getTotalRecords());
        assertEquals(1, pagedResult.getData().size());
        assertEquals("IMPORT", pagedResult.getData().get(0).getType());
        assertEquals("IMPORT", pagedResult.getData().get(0).getTransactionType());
        assertEquals("Laptop Dell XPS 15", pagedResult.getData().get(0).getProductName());
        assertEquals(BigDecimal.valueOf(75000000), pagedResult.getData().get(0).getTotalAmount());
    }

    @Test
    @DisplayName("importStock: Lưu phiếu nhập, tăng tồn kho sản phẩm và ghi nhận giao dịch IMPORT")
    void importStock_ShouldIncreaseStockAndRecordTransaction() {
        ImportRequest request = ImportRequest.builder()
                .code("PN-20261025-101")
                .note("Nhập đợt 1")
                .supplierId(1)
                .items(List.of(
                        StockItemRequest.builder()
                                .productId(1)
                                .quantity(10)
                                .price(BigDecimal.valueOf(20000000))
                                .build()
                ))
                .build();

        when(importReceiptRepository.save(any(ImportReceipt.class))).thenAnswer(invocation -> {
            ImportReceipt r = invocation.getArgument(0);
            r.setId(101);
            return r;
        });

        when(productRepository.findById(1)).thenReturn(Optional.of(normalProduct));

        ReceiptResponse response = inventoryService.importStock(request);

        assertNotNull(response);
        assertEquals("Nhập kho thành công!", response.getMessage());
        assertEquals(101, response.getReceiptId());
        assertEquals(60, normalProduct.getStock()); // 50 + 10 = 60

        verify(productRepository).save(normalProduct);
        verify(stockTransactionRepository).save(argThat(tx ->
                tx.getProductId() == 1 &&
                tx.getTransactionType().equals("IMPORT") &&
                Integer.valueOf(101).equals(tx.getImportReceiptId()) &&
                tx.getExportReceiptId() == null &&
                Integer.valueOf(1).equals(tx.getLineNumber()) &&
                tx.getQuantity() == 10 &&
                tx.getUnitPrice().compareTo(BigDecimal.valueOf(20000000)) == 0
        ));
    }

    @Test
    @DisplayName("exportStock: Đủ hàng -> trừ tồn kho, lưu phiếu xuất và ghi nhận giao dịch EXPORT")
    void exportStock_SufficientStock_ShouldDecreaseStockAndRecordTransaction() {
        ExportRequest request = ExportRequest.builder()
                .code("PX-20261025-202")
                .reason("Xuất bán lẻ")
                .items(List.of(
                        StockItemRequest.builder()
                                .productId(1)
                                .quantity(20)
                                .price(BigDecimal.valueOf(25000000))
                                .build()
                ))
                .build();

        when(exportReceiptRepository.save(any(ExportReceipt.class))).thenAnswer(invocation -> {
            ExportReceipt r = invocation.getArgument(0);
            r.setId(202);
            return r;
        });

        when(productRepository.findById(1)).thenReturn(Optional.of(normalProduct));

        ReceiptResponse response = inventoryService.exportStock(request);

        assertNotNull(response);
        assertEquals("Xuất kho thành công!", response.getMessage());
        assertEquals(202, response.getReceiptId());
        assertEquals(30, normalProduct.getStock()); // 50 - 20 = 30

        verify(productRepository).save(normalProduct);
        verify(stockTransactionRepository).save(argThat(tx ->
                tx.getProductId() == 1 &&
                tx.getTransactionType().equals("EXPORT") &&
                Integer.valueOf(202).equals(tx.getExportReceiptId()) &&
                tx.getImportReceiptId() == null &&
                Integer.valueOf(1).equals(tx.getLineNumber()) &&
                tx.getQuantity() == 20
        ));
    }

    @Test
    @DisplayName("exportStock: Không đủ hàng (stock < quantity) -> Ném lỗi 400 Bad Request và rollback")
    void exportStock_InsufficientStock_ShouldThrow400BadRequest() {
        ExportRequest request = ExportRequest.builder()
                .code("PX-20261025-303")
                .reason("Xuất số lượng lớn")
                .items(List.of(
                        StockItemRequest.builder()
                                .productId(1)
                                .quantity(100) // Tồn chỉ có 50
                                .price(BigDecimal.valueOf(25000000))
                                .build()
                ))
                .build();

        when(exportReceiptRepository.save(any(ExportReceipt.class))).thenAnswer(invocation -> {
            ExportReceipt r = invocation.getArgument(0);
            r.setId(303);
            return r;
        });

        when(productRepository.findById(1)).thenReturn(Optional.of(normalProduct));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> inventoryService.exportStock(request));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("Không đủ hàng: 'Laptop Dell XPS 15'. Tồn: 50, Yêu cầu: 100.", ex.getReason());

        // Đảm bảo không trừ stock và không ghi nhận giao dịch
        assertEquals(50, normalProduct.getStock());
        verify(stockTransactionRepository, never()).save(any(StockTransaction.class));
    }

    @Test
    @DisplayName("importStock: Có supplierId -> Lưu sự kiện vào outbox")
    void importStock_WithSupplierId_ShouldPublishEvent() {
        ImportRequest request = ImportRequest.builder()
                .code("PN-20261025-999")
                .note("Test RabbitMQ")
                .supplierId(1) // có supplierId hợp lệ
                .items(List.of(
                        StockItemRequest.builder()
                                .productId(1)
                                .quantity(5)
                                .price(java.math.BigDecimal.valueOf(10_000_000))
                                .build()
                ))
                .build();

        when(importReceiptRepository.save(any(ImportReceipt.class))).thenAnswer(invocation -> {
            ImportReceipt r = invocation.getArgument(0);
            r.setId(999);
            return r;
        });
        when(productRepository.findById(1)).thenReturn(java.util.Optional.of(normalProduct));

        inventoryService.importStock(request);

        var event = org.mockito.ArgumentCaptor.forClass(com.syncstock.inventory.event.ImportCompletedEvent.class);
        verify(outbox).append(event.capture());
        assertEquals(999, event.getValue().getReceiptId());
        assertEquals(1, event.getValue().getSupplierId());
        assertEquals(new BigDecimal("50000000"), event.getValue().getTotalImportAmount());
    }

    @Test
    @DisplayName("importStock: Không có supplierId (null) -> Từ chối trước khi ghi DB")
    void importStock_NoSupplierId_ShouldNotPublishEvent() {
        ImportRequest request = ImportRequest.builder()
                .code("PN-20261025-888")
                .supplierId(null) // không chọn NCC
                .items(List.of(
                        StockItemRequest.builder()
                                .productId(1)
                                .quantity(3)
                                .price(java.math.BigDecimal.valueOf(5_000_000))
                                .build()
                ))
                .build();

        var error = assertThrows(ResponseStatusException.class, () -> inventoryService.importStock(request));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(supplierClient, importReceiptRepository, productRepository, stockTransactionRepository, outbox);
    }

    @Test
    @DisplayName("importStock: Không truy cập broker trong transaction tạo phiếu")
    void importStock_RabbitMQFails_ShouldNotRollbackTransaction() {
        ImportRequest request = ImportRequest.builder()
                .code("PN-20261025-777")
                .note("Test RabbitMQ down")
                .supplierId(1)
                .items(List.of(
                        StockItemRequest.builder()
                                .productId(1)
                                .quantity(7)
                                .price(java.math.BigDecimal.valueOf(8_000_000))
                                .build()
                ))
                .build();

        when(importReceiptRepository.save(any(ImportReceipt.class))).thenAnswer(invocation -> {
            ImportReceipt r = invocation.getArgument(0);
            r.setId(777);
            return r;
        });
        when(productRepository.findById(1)).thenReturn(java.util.Optional.of(normalProduct));

        // Request persists an event; broker access belongs to the independent worker.
        ReceiptResponse response = assertDoesNotThrow(() -> inventoryService.importStock(request));

        assertNotNull(response);
        assertEquals("Nhập kho thành công!", response.getMessage());
        assertEquals(777, response.getReceiptId());
        verify(outbox).append(any(com.syncstock.inventory.event.ImportCompletedEvent.class));
        // Tồn kho phải được tăng: 50 + 7 = 57
        assertEquals(57, normalProduct.getStock());

        // Vẫn phải lưu product và transaction vào DB
        verify(productRepository).save(normalProduct);
        verify(stockTransactionRepository).save(any(StockTransaction.class));
    }

    @Test
    void filteredHistoryPassesBoundsToRepositoryBeforePagination() {
        var from = LocalDateTime.of(2020, 1, 1, 0, 0);
        var to = from.plusMonths(1);
        var pageable = org.springframework.data.domain.PageRequest.of(1, 100);
        when(stockTransactionRepository.findFilteredHistory(from, to, "IMPORT", pageable))
                .thenReturn(new PageImpl<>(List.of(), pageable, 205));
        var result = inventoryService.getTransactionHistory(2, 100, from, to, "IMPORT");
        assertEquals(205, result.getTotalRecords());
        assertEquals(3, result.getTotalPages());
        verify(stockTransactionRepository).findFilteredHistory(from, to, "IMPORT", pageable);
        verify(stockTransactionRepository, never()).findTransactionHistoryPage(any());
    }
}
