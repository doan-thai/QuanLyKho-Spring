package com.syncstock.inventory.repository;

import com.syncstock.inventory.dto.ProductUpsertRequest;
import com.syncstock.inventory.entity.StockTransaction;
import com.syncstock.inventory.service.ProductService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"}, showSql = false)
@Import(ProductService.class)
class ProductSkuTest {
    @Autowired ProductService service;
    @Autowired StockTransactionRepository history;
    @Autowired EntityManager entities;

    private ProductUpsertRequest request(String sku) {
        return ProductUpsertRequest.builder().sku(sku).name("Same name").category("C").unit("item").build();
    }

    @Test
    void searchesCanonicalSkuAndNameWithoutMergingSameNameProducts() {
        var first = service.createProduct(request(" a_01 "));
        var second = service.createProduct(request("A-02"));
        assertNotEquals(first.getId(), second.getId());
        assertEquals(2, service.getProducts("Same", null, 1, 10).getTotalRecords());
        assertEquals(first.getId(), service.getProducts(null, null, 1, 10, null, " a_01 ").getData().getFirst().getId());
        assertEquals(1, service.getProducts(null, null, 1, 10, "a_", null).getTotalRecords());
        assertEquals(2, service.getProducts(null, null, 1, 10, "same", null).getTotalRecords());
        assertEquals(0, service.getProducts("Different", null, 1, 10, "A_01", null).getTotalRecords());
        assertEquals(0, service.getProducts(null, null, 1, 10, "%", null).getTotalRecords());
    }

    @Test
    void sameSkuWithDifferentCaseIsAcceptedOnUpdateAndHistoryCarriesSku() {
        var product = service.createProduct(request("A-01"));
        service.updateProduct(product.getId(), request(" a-01 "));
        history.saveAndFlush(StockTransaction.builder().productId(product.getId()).quantity(2)
                .transactionType("IMPORT").transactionDate(LocalDateTime.now()).build());
        entities.clear();
        var tx = history.findTransactionHistoryPage(PageRequest.of(0, 10)).getContent().getFirst();
        assertEquals("A-01", tx.getSku());
        assertEquals(product.getId(), tx.getProductId());
    }
}
