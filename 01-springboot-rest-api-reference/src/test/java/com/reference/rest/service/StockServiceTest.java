package com.reference.rest.service;

import com.reference.rest.application.port.in.ProductUseCase;
import com.reference.rest.domain.exception.InsufficientStockException;
import com.reference.rest.domain.exception.InvalidOperationException;
import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.in.web.controller.StockController;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.StockAdjustmentRequest;
import com.reference.rest.infrastructure.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    @Mock ProductUseCase productUseCase;
    @Mock CurrentUser currentUser;
    @InjectMocks StockController controller;

    private final UUID id = UUID.randomUUID();

    private Product product(int stock) {
        return Product.builder().id(id).sku("SKU-1").name("P").price(BigDecimal.TEN).stockQuantity(stock).active(true).build();
    }

    private StockAdjustmentRequest adjustment(int qty) {
        StockAdjustmentRequest r = new StockAdjustmentRequest();
        r.setQuantity(qty);
        r.setReason("test");
        r.setType("ADJUSTMENT");
        return r;
    }

    @Test
    void positive_adjustment_adds_stock() {
        when(productUseCase.getProductById(id)).thenReturn(product(50));
        when(currentUser.requireId()).thenReturn(UUID.randomUUID());
        when(productUseCase.updateProduct(eq(id), any(), any())).thenReturn(product(60));

        Map<String, Object> body = controller.adjust(id, adjustment(10)).getBody();

        assertThat(body).containsEntry("previousStock", 50).containsEntry("currentStock", 60);
    }

    @Test
    void adjustment_below_zero_is_rejected() {
        when(productUseCase.getProductById(id)).thenReturn(product(3));

        assertThatThrownBy(() -> controller.adjust(id, adjustment(-10)))
            .isInstanceOf(InsufficientStockException.class);
        verify(productUseCase, never()).updateProduct(any(), any(), any());
    }

    @Test
    void zero_adjustment_is_rejected() {
        assertThatThrownBy(() -> controller.adjust(id, adjustment(0)))
            .isInstanceOf(InvalidOperationException.class);
    }

    @Test
    void reserve_more_than_available_is_rejected() {
        when(productUseCase.getProductById(id)).thenReturn(product(2));

        assertThatThrownBy(() -> controller.reserve(id, 5, "order-1"))
            .isInstanceOf(InsufficientStockException.class);
    }

    @Test
    void reserve_reduces_stock() {
        when(productUseCase.getProductById(id)).thenReturn(product(100));
        when(currentUser.requireId()).thenReturn(UUID.randomUUID());
        when(productUseCase.updateProduct(eq(id), argThat(r -> r.getStockQuantity() == 90), any())).thenReturn(product(90));

        assertThat(controller.reserve(id, 10, "order-1").getBody())
            .containsEntry("remaining", 90).containsEntry("status", "RESERVED");
    }

    @Test
    void status_flags_low_stock() {
        when(productUseCase.getProductById(id)).thenReturn(product(5));

        assertThat(controller.status(id).getBody()).containsEntry("lowStock", true).containsEntry("inStock", true);
    }
}
