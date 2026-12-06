package com.syncstock.common.exception;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("OptimisticLockingFailureException -> trả về 409 Conflict và không lộ thông tin nội bộ")
    void handleOptimisticLockingFailure_ShouldReturn409Conflict() throws Exception {
        mockMvc.perform(get("/test/optimistic-lock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(containsString("Dữ liệu vừa được cập nhật bởi người khác")))
                .andExpect(jsonPath("$.message").value(not(containsString("Row was updated"))));
    }

    @Test
    @DisplayName("Subclass của OptimisticLockingFailureException (như ObjectOptimisticLockingFailureException) -> trả về 409 Conflict")
    void handleOptimisticLockingFailureSubclass_ShouldReturn409Conflict() throws Exception {
        mockMvc.perform(get("/test/optimistic-lock-subclass"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(containsString("Dữ liệu vừa được cập nhật bởi người khác")))
                .andExpect(jsonPath("$.message").value(not(containsString("Row was updated"))));
    }

    private static class SimulatedObjectOptimisticLockingFailureException extends OptimisticLockingFailureException {
        SimulatedObjectOptimisticLockingFailureException(String msg) {
            super(msg);
        }
    }

    @RestController
    private static class TestController {
        @GetMapping("/test/optimistic-lock")
        public void throwOptimisticLock() {
            throw new OptimisticLockingFailureException("Row was updated or deleted by another transaction");
        }

        @GetMapping("/test/optimistic-lock-subclass")
        public void throwOptimisticLockSubclass() {
            throw new SimulatedObjectOptimisticLockingFailureException("Row was updated or deleted by another transaction");
        }
    }
}
