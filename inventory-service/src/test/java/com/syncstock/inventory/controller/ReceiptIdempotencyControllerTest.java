package com.syncstock.inventory.controller;

import com.syncstock.inventory.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReceiptIdempotencyControllerTest {
    @Test
    void bothCreateEndpointsRequireHeaderBeforeCallingService() throws Exception {
        InventoryService service = mock(InventoryService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new InventoryController(service)).build();
        for (String operation : new String[]{"import", "export"}) {
            mvc.perform(post("/api/inventory/" + operation).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"items\":[{\"productId\":1,\"quantity\":1}]}"))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }
}
