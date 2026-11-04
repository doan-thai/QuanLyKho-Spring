package com.syncstock.inventory.service;

import com.syncstock.inventory.dto.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class ReceiptConstraintsIntegrationTest {
    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.33");
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        String signingKey = UUID.randomUUID().toString();
        registry.add("jwt.secret", () -> signingKey);
    }

    @org.springframework.boot.test.mock.mockito.MockBean
    com.syncstock.inventory.client.SupplierClient supplierClient;
    @org.junit.jupiter.api.BeforeEach
    void supplierAvailable() {
        org.mockito.Mockito.when(supplierClient.requireActive(1)).thenReturn(
                new com.syncstock.inventory.client.SupplierClient.Supplier(1, "Supplier", true));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @SpyBean InventoryService inventory;
    private int productId;

    @BeforeEach
    void prepare() {
        jdbc.update("DELETE FROM stock_transactions");
        jdbc.update("DELETE FROM import_receipts");
        jdbc.update("DELETE FROM export_receipts");
        jdbc.update("DELETE FROM products");
        jdbc.update("INSERT INTO products(sku,category,min_stock,name,stock,unit,version) VALUES ('TEST-RECEIPT','test',0,'product',10,'item',0)");
        productId = jdbc.queryForObject("SELECT id FROM products", Integer.class);
    }

    private StockItemRequest item(int id, int quantity) {
        return StockItemRequest.builder().productId(id).quantity(quantity).price(java.math.BigDecimal.ZERO).build();
    }

    private ReceiptResponse create(String type, String code, List<StockItemRequest> items) {
        return type.equals("import")
                ? inventory.importStock(ImportRequest.builder().supplierId(1).code(code).items(items).build())
                : inventory.exportStock(ExportRequest.builder().code(code).items(items).build());
    }

    @ParameterizedTest
    @ValueSource(strings = {"import", "export"})
    void userCodeCollisionReturnsConflictWithoutChangingStockOrHistory(String type) {
        create(type, "USER-CODE", List.of(item(productId, 2)));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> create(type, " user-code ", List.of(item(productId, 2))));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("Mã phiếu đã tồn tại. Vui lòng chọn mã khác.", error.getReason());
        assertCounts(type, 1, 1, type.equals("import") ? 12 : 8);
        verify(inventory, never()).generateReceiptCode(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"import", "export"})
    void missingIdempotencyHeaderReturnsBadRequest(String type) throws Exception {
        mvc.perform(post("/api/inventory/" + type).with(user(com.syncstock.common.security.UserPrincipal.builder()
                        .userId(123).username("warehouse").role("Admin").active(true).build()))
                        .with(csrf()).contentType("application/json")
                        .content("{\"supplierId\":1,\"items\":[{\"productId\":" + productId + ",\"quantity\":2,\"price\":0}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Thiếu header Idempotency-Key"));
        assertCounts(type, 0, 0, 10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"import", "export"})
    void duplicateCodeHttpResponseContainsBusinessMessage(String type) throws Exception {
        create(type, "HTTP-CODE", List.of(item(productId, 2)));
        mvc.perform(post("/api/inventory/" + type).with(user(com.syncstock.common.security.UserPrincipal.builder()
                        .userId(123).username("warehouse").role("Admin").active(true).build()))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .with(csrf()).contentType("application/json")
                        .content("{\"code\":\"HTTP-CODE\",\"supplierId\":1,\"items\":[{\"productId\":" + productId + ",\"quantity\":2,\"price\":0}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Mã phiếu đã tồn tại. Vui lòng chọn mã khác."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"import", "export"})
    void generatedCollisionRetriesInFreshTransactionAndCommitsOnlyOnce(String type) {
        create(type, "COLLISION", List.of(item(productId, 2)));
        String prefix = type.equals("import") ? "PN" : "PX";
        doReturn("COLLISION", "COLLISION", "COLLISION", "NEW-CODE").when(inventory).generateReceiptCode(prefix);
        assertEquals("NEW-CODE", create(type, null, List.of(item(productId, 2))).getCode());
        verify(inventory, times(4)).generateReceiptCode(prefix);
        assertCounts(type, 2, 2, type.equals("import") ? 14 : 6);
    }

    @ParameterizedTest
    @ValueSource(strings = {"import", "export"})
    void generatedCollisionStopsAfterThreeRetries(String type) {
        create(type, "COLLISION", List.of(item(productId, 2)));
        String prefix = type.equals("import") ? "PN" : "PX";
        doReturn("COLLISION").when(inventory).generateReceiptCode(prefix);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> create(type, null, List.of(item(productId, 2))));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(inventory, times(4)).generateReceiptCode(prefix);
        assertCounts(type, 1, 1, type.equals("import") ? 12 : 8);
    }

    @ParameterizedTest
    @ValueSource(strings = {"import", "export"})
    void invalidSecondLineRollsBackReceiptHistoryAndFirstLineStock(String type) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> create(type, "ROLLBACK", List.of(item(productId, 2), item(productId, 0))));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertCounts(type, 0, 0, 10);
    }

    @Test
    void insufficientStockOnSecondLineRollsBackEverything() {
        assertThrows(ResponseStatusException.class,
                () -> create("export", "INSUFFICIENT", List.of(item(productId, 2), item(productId, 100))));
        assertCounts("export", 0, 0, 10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"import", "export"})
    void receiptLinesKeepRequestOrderIncludingRepeatedProducts(String type) {
        ReceiptResponse receipt = create(type, "LINKED", List.of(item(productId, 2), item(productId, 3)));
        var rows = jdbc.queryForList("SELECT import_receipt_id,export_receipt_id,line_number,quantity "
                + "FROM stock_transactions ORDER BY line_number");
        assertEquals(2, rows.size());
        for (int i = 0; i < rows.size(); i++) {
            assertEquals(receipt.getReceiptId(), rows.get(i).get(type + "_receipt_id"));
            assertNull(rows.get(i).get(type.equals("import") ? "export_receipt_id" : "import_receipt_id"));
            assertEquals(i + 1, rows.get(i).get("line_number"));
            assertEquals(i + 2, rows.get(i).get("quantity"));
        }
        assertCounts(type, 1, 2, type.equals("import") ? 15 : 5);
    }

    private void assertCounts(String type, int receipts, int history, int stock) {
        assertEquals(receipts, jdbc.queryForObject("SELECT COUNT(*) FROM " + type + "_receipts", Integer.class));
        assertEquals(history, jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions", Integer.class));
        assertEquals(stock, jdbc.queryForObject("SELECT stock FROM products WHERE id=?", Integer.class, productId));
    }
}
