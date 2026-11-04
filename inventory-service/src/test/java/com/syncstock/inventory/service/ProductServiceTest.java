package com.syncstock.inventory.service;

import com.syncstock.inventory.dto.PagedResult;
import com.syncstock.inventory.dto.ProductUpsertRequest;
import com.syncstock.inventory.dto.UploadImageResponse;
import com.syncstock.inventory.entity.Product;
import com.syncstock.inventory.repository.ProductRepository;
import com.syncstock.inventory.repository.StockTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private StockTransactionRepository stockTransactionRepository;

    @InjectMocks
    private ProductService productService;

    @TempDir
    Path tempUploadDir;

    private Product sampleProduct;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(productService, "uploadDir", tempUploadDir.toString());

        sampleProduct = Product.builder()
                .id(1).sku("DELL-1")
                .name("Laptop Dell XPS 15")
                .category("Điện tử")
                .unit("Cái")
                .stock(50)
                .minStock(10)
                .imageUrl(null)
                .version(0L)
                .build();
    }

    @Test
    @DisplayName("getProducts: Trả về phân trang đúng chuẩn PagedResult { totalRecords, pageNumber, pageSize, totalPages, data }")
    void getProducts_ShouldReturnPagedResult() {
        Page<Product> page = new PageImpl<>(List.of(sampleProduct), Pageable.ofSize(10), 1);
        when(productRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);

        PagedResult<Product> result = productService.getProducts("Dell", "Điện tử", 1, 10);

        assertNotNull(result);
        assertEquals(1, result.getTotalRecords());
        assertEquals(1, result.getPageNumber());
        assertEquals(10, result.getPageSize());
        assertEquals(1, result.getTotalPages());
        assertEquals(1, result.getData().size());
        assertEquals("Laptop Dell XPS 15", result.getData().get(0).getName());
    }

    @Test
    @DisplayName("getProductById: Khi tìm thấy -> trả về Product")
    void getProductById_Found_ShouldReturnProduct() {
        when(productRepository.findById(1)).thenReturn(Optional.of(sampleProduct));

        Product product = productService.getProductById(1);

        assertNotNull(product);
        assertEquals(1, product.getId());
        assertEquals("Laptop Dell XPS 15", product.getName());
    }

    @Test
    @DisplayName("getProductById: Khi không tìm thấy -> ném lỗi 404")
    void getProductById_NotFound_ShouldThrow404() {
        when(productRepository.findById(999)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> productService.getProductById(999));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    @DisplayName("createProduct: Lưu sản phẩm mới thành công")
    void createProduct_ShouldSaveAndReturnProduct() {
        ProductUpsertRequest request = ProductUpsertRequest.builder().sku("DELL-1")
                .name("Bàn phím cơ Logitech")
                .category("Điện tử")
                .unit("Cái")
                .stock(100)
                .minStock(20)
                .imageUrl("/images/keyboard.png")
                .build();

        when(productRepository.saveAndFlush(any(Product.class))).thenAnswer(invocation -> {
            Product p = invocation.getArgument(0);
            p.setId(2);
            return p;
        });

        Product created = productService.createProduct(request);

        assertNotNull(created);
        assertEquals(2, created.getId());
        assertEquals("Bàn phím cơ Logitech", created.getName());
        assertEquals(100, created.getStock());
    }

    @Test
    @DisplayName("updateProduct: Cập nhật thông tin sản phẩm - chưa có giao dịch -> cho phép cập nhật stock")
    void updateProduct_NoTransactions_ShouldUpdateFields() {
        when(productRepository.findById(1)).thenReturn(Optional.of(sampleProduct));
        when(stockTransactionRepository.existsByProductId(1)).thenReturn(false);

        ProductUpsertRequest request = ProductUpsertRequest.builder()
                .id(1).sku("DELL-1")
                .name("Laptop Dell XPS 15 Updated")
                .category("Điện tử")
                .unit("Cái")
                .stock(60)
                .minStock(15)
                .imageUrl("/images/new.png")
                .build();

        productService.updateProduct(1, request);

        verify(productRepository).save(sampleProduct);
        assertEquals("Laptop Dell XPS 15 Updated", sampleProduct.getName());
        assertEquals(60, sampleProduct.getStock()); // Cho phép update stock vì chưa có giao dịch
        assertEquals(15, sampleProduct.getMinStock());
    }

    @Test
    @DisplayName("updateProduct: Đã có giao dịch -> giữ nguyên stock (bảo vệ toàn vẹn), chỉ cập nhật các trường metadata")
    void updateProduct_WithTransactions_ShouldProtectStock() {
        when(productRepository.findById(1)).thenReturn(Optional.of(sampleProduct));
        when(stockTransactionRepository.existsByProductId(1)).thenReturn(true);

        ProductUpsertRequest request = ProductUpsertRequest.builder()
                .id(1).sku("DELL-1")
                .name("Laptop Dell Updated")
                .category("Điện tử")
                .unit("Chiếc")
                .stock(999) // Giá trị này phải bị bỏ qua
                .minStock(20)
                .imageUrl(null)
                .build();

        productService.updateProduct(1, request);

        verify(productRepository).save(sampleProduct);
        assertEquals("Laptop Dell Updated", sampleProduct.getName());
        assertEquals(50, sampleProduct.getStock()); // Stock phải giữ nguyên = 50
        assertEquals(20, sampleProduct.getMinStock());
    }

    @Test
    @DisplayName("deleteProduct: Xóa sản phẩm thành công khi chưa có giao dịch")
    void deleteProduct_NoTransactions_ShouldDelete() {
        when(productRepository.findById(1)).thenReturn(Optional.of(sampleProduct));
        when(stockTransactionRepository.existsByProductId(1)).thenReturn(false);

        productService.deleteProduct(1);

        verify(productRepository).delete(sampleProduct);
    }

    @Test
    @DisplayName("deleteProduct: Đã có giao dịch -> ném lỗi 400 Bad Request, không được xóa")
    void deleteProduct_WithTransactions_ShouldThrow400() {
        when(productRepository.findById(1)).thenReturn(Optional.of(sampleProduct));
        when(stockTransactionRepository.existsByProductId(1)).thenReturn(true);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> productService.deleteProduct(1));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Không thể xóa sản phẩm đã phát sinh lịch sử giao dịch nhập/xuất kho."));
        verify(productRepository, never()).delete(any(Product.class));
    }

    @Test
    @DisplayName("uploadProductImage: File rỗng -> ném lỗi 400 Bad Request")
    void uploadImage_EmptyFile_ShouldThrow400() {
        MockMultipartFile emptyFile = new MockMultipartFile("file", "test.png", "image/png", new byte[0]);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> productService.uploadProductImage(emptyFile));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Không có file nào được chọn hoặc file rỗng."));
    }

    @Test
    @DisplayName("uploadProductImage: Kích thước vượt quá 5MB -> ném lỗi 400 Bad Request")
    void uploadImage_Exceeds5MB_ShouldThrow400() {
        byte[] largeBytes = new byte[6 * 1024 * 1024]; // 6MB
        MockMultipartFile largeFile = new MockMultipartFile("file", "large.png", "image/png", largeBytes);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> productService.uploadProductImage(largeFile));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Kích thước file vượt quá giới hạn 5MB."));
    }

    @Test
    @DisplayName("uploadProductImage: Định dạng không hợp lệ -> ném lỗi 400 Bad Request")
    void uploadImage_InvalidExtension_ShouldThrow400() {
        MockMultipartFile textFile = new MockMultipartFile("file", "script.exe", "application/octet-stream", "bad".getBytes());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> productService.uploadProductImage(textFile));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Định dạng ảnh không hợp lệ"));
    }

    @Test
    @DisplayName("uploadProductImage: File ảnh hợp lệ -> Lưu file và trả về URL")
    void uploadImage_ValidFile_ShouldSucceed() throws Exception {
        var bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), "jpeg", bytes));
        MockMultipartFile validFile = new MockMultipartFile("file", "photo.jpg", "image/jpeg", bytes.toByteArray());

        UploadImageResponse response = productService.uploadProductImage(validFile);

        assertNotNull(response);
        assertTrue(response.getUrl().startsWith("/images/"));
        assertTrue(response.getUrl().endsWith(".jpg"));
        assertEquals("Upload ảnh thành công!", response.getMessage());
    }

    @Test
    void normalizesSkuAndRejectsDuplicateIgnoringCase() {
        var request = ProductUpsertRequest.builder().sku("  dell-1  ").name("Same name").category("C").unit("U").build();
        when(productRepository.saveAndFlush(any(Product.class))).thenAnswer(call -> call.getArgument(0));
        assertEquals("DELL-1", productService.createProduct(request).getSku());
        when(productRepository.existsBySku("DELL-1")).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> productService.createProduct(request)).getStatusCode());
        verify(productRepository, times(1)).saveAndFlush(any(Product.class));
    }

    @Test
    void rejectsMissingInvalidAndReservedSku() {
        for (String sku : new String[]{"", " ", "a b", "É", "-ABC", "A".repeat(65), "sp-12"}) {
            var request = ProductUpsertRequest.builder().sku(sku).build();
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                    () -> productService.createProduct(request)).getStatusCode());
        }
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> productService.createProduct(ProductUpsertRequest.builder().build())).getStatusCode());
        verifyNoInteractions(productRepository);
    }

    @Test
    void skuIsImmutableEvenWithoutHistory() {
        when(productRepository.findById(1)).thenReturn(Optional.of(sampleProduct));
        var request = ProductUpsertRequest.builder().sku("NEW-SKU").build();
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> productService.updateProduct(1, request)).getStatusCode());
        assertEquals("DELL-1", sampleProduct.getSku());
        verify(productRepository, never()).save(any());
    }

    @Test
    void concurrentUniqueConstraintFailureIsConflict() {
        var request = ProductUpsertRequest.builder().sku("DELL-1").name("P").category("C").unit("U").build();
        when(productRepository.saveAndFlush(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("uk_products_sku"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> productService.createProduct(request)).getStatusCode());
    }
}
