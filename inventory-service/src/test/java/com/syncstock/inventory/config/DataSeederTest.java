package com.syncstock.inventory.config;

import com.syncstock.inventory.entity.Product;
import com.syncstock.inventory.repository.CategoryRepository;
import com.syncstock.inventory.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DataSeederTest {
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void sampleProductsHaveDistinctCanonicalSkuOnFreshDatabase() {
        var categories = mock(CategoryRepository.class);
        var products = mock(ProductRepository.class);
        new DataSeeder(categories, products).run();
        ArgumentCaptor<List<Product>> saved = ArgumentCaptor.forClass((Class) List.class);
        verify(products).saveAll(saved.capture());
        var rows = saved.getValue();
        assertEquals(20, rows.size());
        assertEquals(20, rows.stream().map(Product::getSku).distinct().count());
        for (var row : rows) assertTrue(row.getSku().matches("DEMO-[0-9]{3}"));
        assertEquals("DEMO-001", rows.getFirst().getSku());
        assertEquals(50, rows.getFirst().getStock());
    }

    @Test
    void existingProductsAreNotReseededOrRenumbered() {
        var categories = mock(CategoryRepository.class);
        var products = mock(ProductRepository.class);
        when(products.count()).thenReturn(2L);
        new DataSeeder(categories, products).run();
        verify(products, never()).saveAll(any());
    }
}
