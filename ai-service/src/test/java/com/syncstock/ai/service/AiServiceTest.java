package com.syncstock.ai.service;

import com.syncstock.ai.client.InventoryClient;
import com.syncstock.ai.dto.ChatRequest;
import com.syncstock.ai.dto.StockItemDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiServiceTest {
    @Mock private InventoryClient inventoryClient;
    @Mock private RestClient externalClient;
    private AiService service;

    @BeforeEach
    void setUp() {
        service = new AiService(inventoryClient, "", "model", true, externalClient);
    }

    private StockItemDto item(int id, boolean low) {
        return StockItemDto.builder().id(id).name("Product " + id).category("Category")
                .unit("Cái").stock(low ? 1 : 100).minStock(10).isLowStock(low)
                .imageUrl("private-image").build();
    }

    private List<StockItemDto> items(int count, boolean low) {
        List<StockItemDto> result = new ArrayList<>();
        for (int i = 1; i <= count; i++) result.add(item(i, low));
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> details(Map<String, Object> context) {
        return (List<Map<String, Object>>) context.get("items");
    }

    @Test
    void nullAndEmptyStockHaveZeroTotalsAndNoDetails() {
        for (List<StockItemDto> stock : java.util.Arrays.asList(null, List.<StockItemDto>of())) {
            Map<String, Object> context = service.buildInventoryContext(stock, "", true);
            assertThat(context).containsEntry("totalItems", 0).containsEntry("totalStock", 0L)
                    .containsEntry("lowStockItems", 0L);
            assertThat(details(context)).isEmpty();
        }
    }

    @Test
    void smallAndExactlyThirtyRelevantListsAreComplete() {
        for (int size : List.of(15, 30)) {
            Map<String, Object> context = service.buildInventoryContext(items(size, false), "Category", false);
            assertThat(details(context)).hasSize(size);
            assertThat(details(context).get(size - 1)).containsEntry("name", "Product " + size);
            assertThat(context).containsEntry("omittedItems", 0);
        }
    }

    @Test
    void moreThanThirtyMatchesHasHardCapAndAccurateOmittedCount() {
        Map<String, Object> context = service.buildInventoryContext(items(50, false), "Category", false);
        assertThat(details(context)).hasSize(30);
        assertThat(context).containsEntry("selectedItems", 50).containsEntry("omittedItems", 20);
    }

    @Test
    void unknownOrNullQuestionDoesNotShareUnrelatedProducts() {
        for (String question : java.util.Arrays.asList("unknown", "", null)) {
            Map<String, Object> context = service.buildInventoryContext(items(40, false), question, false);
            assertThat(details(context)).isEmpty();
            assertThat(context).containsOnlyKeys("selectedItems", "omittedItems", "items")
                    .containsEntry("selectedItems", 0);
        }
    }

    @Test
    void productAndCategoryMatchesIncludeRelevantItemAtEndOfLargeList() {
        List<StockItemDto> stock = items(40, false);
        StockItemDto target = item(99, false);
        target.setName("Bàn phím cơ");
        target.setCategory("Ngoại vi");
        stock.add(target);
        for (String question : List.of("Còn bao nhiêu BÀN PHÍM CƠ?", "Tồn kho NGOẠI VI?")) {
            List<Map<String, Object>> result = details(service.buildInventoryContext(stock, question, false));
            assertThat(result).hasSize(1);
            assertThat(result.getFirst()).containsEntry("name", "Bàn phím cơ");
        }
    }

    @Test
    void summaryIncludesOnlyLowStockEvenAtEndOfLargeList() {
        List<StockItemDto> stock = items(50, false);
        stock.add(item(51, true));
        stock.add(item(52, true));
        stock.add(item(53, true));
        Map<String, Object> context = service.buildInventoryContext(stock, "", true);
        assertThat(context).containsEntry("lowStockItems", 3L);
        assertThat(details(context)).extracting(i -> i.get("name"))
                .containsExactly("Product 51", "Product 52", "Product 53");
        assertThat(details(context)).allSatisfy(i -> assertThat(i).containsEntry("lowStock", true));
    }

    @Test
    void lowStockListAlsoHasHardCap() {
        Map<String, Object> context = service.buildInventoryContext(items(55, true), "thiếu", false);
        assertThat(details(context)).hasSize(30);
        assertThat(context).containsEntry("lowStockItems", 55L).containsEntry("omittedItems", 25);
    }

    @Test
    void totalsDoNotShareProductDetails() {
        Map<String, Object> context = service.buildInventoryContext(
                List.of(item(1, false), item(2, true), item(3, false)), "tổng kho", false);
        assertThat(context).containsEntry("totalItems", 3).containsEntry("totalStock", 201L)
                .containsEntry("lowStockItems", 1L);
        assertThat(details(context)).isEmpty();
    }

    @Test
    void nullableFieldsAreHandledAndSensitiveFieldsAreExcluded() {
        StockItemDto target = item(1, true);
        target.setName(null);
        target.setCategory(null);
        target.setUnit(null);
        target.setStock(null);
        target.setMinStock(null);
        Map<String, Object> context = service.buildInventoryContext(List.of(target), null, true);
        assertThat(context).containsEntry("totalStock", 0L);
        assertThat(details(context).getFirst()).containsOnlyKeys("name", "unit", "stock", "minStock", "lowStock")
                .containsEntry("name", "").containsEntry("unit", "").containsEntry("stock", null);
    }

    @Test
    void missingOrShortKeyFallsBackWithoutUsingTransport() {
        when(inventoryClient.getStock()).thenReturn(items(5, false));
        for (String key : java.util.Arrays.asList(null, "", "short123")) {
            AiService local = new AiService(inventoryClient, key, "model", true, externalClient);
            assertThat(local.chat(ChatRequest.builder().message("tổng kho").build()).getAnswer())
                    .contains("5 loại mặt hàng");
            assertThat(local.generateSummary().getAnswer()).contains("5 sản phẩm");
        }
        verifyNoInteractions(externalClient);
    }

    @Test
    void blankQuestionDoesNotFetchStockOrCallTransport() {
        assertThat(service.chat(null).getAnswer()).contains("Xin chào");
        verifyNoInteractions(inventoryClient, externalClient);
    }
}
