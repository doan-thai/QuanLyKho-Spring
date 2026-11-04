package com.syncstock.inventory.service;

import com.syncstock.inventory.dto.PagedResult;
import com.syncstock.inventory.dto.ProductUpsertRequest;
import com.syncstock.inventory.dto.UploadImageResponse;
import com.syncstock.inventory.entity.Product;
import com.syncstock.inventory.repository.ProductRepository;
import com.syncstock.inventory.repository.StockTransactionRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final StockTransactionRepository stockTransactionRepository;

    @Value("${file.upload-dir:uploads/images}")
    private String uploadDir;

    private static final long MAX_FILE_SIZE = 5 * 1024 * 1024; // 5MB
    private static final int MAX_IMAGE_DIMENSION = 8192;
    private static final long MAX_IMAGE_PIXELS = 16_000_000;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp");
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp"
    );

    @Transactional(readOnly = true)
    public PagedResult<Product> getProducts(String searchName, String category, int pageNumber, int pageSize) {
        return getProducts(searchName, category, pageNumber, pageSize, null, null);
    }

    @Transactional(readOnly = true)
    public PagedResult<Product> getProducts(String searchName, String category, int pageNumber, int pageSize, String search, String sku) {
        int safePageNumber = Math.max(1, pageNumber);
        int safePageSize = Math.max(1, Math.min(pageSize, 500));

        Specification<Product> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (searchName != null && !searchName.trim().isEmpty()) {
                predicates.add(cb.like(cb.lower(root.get("name")), "%" + searchName.trim().toLowerCase() + "%"));
            }

            if (search != null && !search.isBlank()) {
                String term = search.trim().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
                predicates.add(cb.or(cb.like(cb.lower(root.get("name")), "%" + term + "%", '!'),
                        cb.like(cb.lower(root.get("sku")), "%" + term + "%", '!')));
            }
            if (sku != null) predicates.add(cb.equal(root.get("sku"), normalizeSku(sku)));

            if (category != null && !category.trim().isEmpty() && !category.equalsIgnoreCase("Tất cả")) {
                predicates.add(cb.equal(cb.lower(root.get("category")), category.trim().toLowerCase()));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Pageable pageable = PageRequest.of(safePageNumber - 1, safePageSize, Sort.by(Sort.Direction.ASC, "id"));
        Page<Product> page = productRepository.findAll(spec, pageable);

        int totalPages = page.getTotalPages();
        if (page.getTotalElements() == 0) {
            totalPages = 0;
        }

        return PagedResult.<Product>builder()
                .totalRecords(page.getTotalElements())
                .pageNumber(safePageNumber)
                .pageSize(safePageSize)
                .totalPages(totalPages)
                .data(page.getContent())
                .build();
    }

    @Transactional(readOnly = true)
    public Product getProductById(Integer id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy sản phẩm với ID: " + id));
    }

    @Transactional
    public Product createProduct(ProductUpsertRequest request) {
        String sku = normalizeSku(request.getSku());
        if (sku.matches("SP-[0-9]+")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SKU SP-<số> dành riêng cho sản phẩm cũ.");
        if (productRepository.existsBySku(sku)) throw skuConflict();
        Product product = Product.builder()
                .sku(sku)
                .name(request.getName().trim())
                .category(request.getCategory().trim())
                .unit(request.getUnit().trim())
                .stock(Math.max(0, request.getStock() != null ? request.getStock() : 0))
                .minStock(Math.max(0, request.getMinStock() != null ? request.getMinStock() : 10))
                .imageUrl(request.getImageUrl() != null && !request.getImageUrl().trim().isEmpty() ? request.getImageUrl().trim() : null)
                .build();

        try {
            return productRepository.saveAndFlush(product);
        } catch (DataIntegrityViolationException error) {
            Throwable cause = error;
            while (cause != null) {
                if (cause.getMessage() != null && cause.getMessage().toLowerCase(Locale.ROOT).contains("uk_products_sku")) throw skuConflict();
                cause = cause.getCause();
            }
            throw error;
        }
    }

    @Transactional
    public void updateProduct(Integer id, ProductUpsertRequest request) {
        Product product = getProductById(id);

        if (!product.getSku().equals(normalizeSku(request.getSku()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Không được thay đổi SKU sản phẩm.");
        }
        product.setName(request.getName().trim());
        product.setCategory(request.getCategory().trim());
        product.setUnit(request.getUnit().trim());
        // Bảo vệ tính toàn vẹn: nếu sản phẩm đã có lịch sử giao dịch thì giữ nguyên stock
        // (stock chỉ được thay đổi qua phiếu nhập/xuất kho).
        // Nếu chưa có giao dịch nào, cho phép đặt lại stock ban đầu.
        boolean hasTransactions = stockTransactionRepository.existsByProductId(id);
        if (!hasTransactions) {
            product.setStock(Math.max(0, request.getStock() != null ? request.getStock() : 0));
        }
        product.setMinStock(Math.max(0, request.getMinStock() != null ? request.getMinStock() : 10));
        product.setImageUrl(request.getImageUrl() != null && !request.getImageUrl().trim().isEmpty() ? request.getImageUrl().trim() : null);

        productRepository.save(product);
    }

    @Transactional
    public void deleteProduct(Integer id) {
        Product product = getProductById(id);
        if (stockTransactionRepository.existsByProductId(id)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Không thể xóa sản phẩm đã phát sinh lịch sử giao dịch nhập/xuất kho."
            );
        }
        productRepository.delete(product);
    }

    private static String normalizeSku(String value) {
        String sku = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!sku.matches("[A-Z0-9][A-Z0-9._-]{0,63}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "SKU bắt buộc, tối đa 64 ký tự A-Z, 0-9, dấu chấm, gạch dưới hoặc gạch ngang.");
        }
        return sku;
    }

    private static ResponseStatusException skuConflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "SKU đã tồn tại.");
    }

    public UploadImageResponse uploadProductImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không có file nào được chọn hoặc file rỗng.");
        }

        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kích thước file vượt quá giới hạn 5MB.");
        }

        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên file không hợp lệ.");
        }

        String extension = "";
        int dotIndex = originalFilename.lastIndexOf('.');
        if (dotIndex >= 0) {
            extension = originalFilename.substring(dotIndex).toLowerCase(Locale.ROOT);
        }

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Định dạng ảnh không hợp lệ. Chỉ chấp nhận .jpg, .jpeg, .png, .webp.");
        }

        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Content-Type không hợp lệ cho file ảnh.");
        }

        byte[] content;
        try (InputStream input = file.getInputStream()) {
            // Enforce the limit on actual bytes as well as MultipartFile metadata.
            content = input.readNBytes((int) MAX_FILE_SIZE + 1);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể đọc file ảnh.");
        }
        if (content.length > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kích thước file vượt quá giới hạn 5MB.");
        }
        validateImage(content, extension, contentType.toLowerCase(Locale.ROOT));

        Path temporaryFile = null;
        try {
            Path targetDir = Paths.get(uploadDir).toAbsolutePath().normalize();
            Files.createDirectories(targetDir);

            String uniqueFileName = UUID.randomUUID().toString().replace("-", "") + extension;
            Path targetPath = targetDir.resolve(uniqueFileName);

            temporaryFile = Files.createTempFile(targetDir, ".upload-", ".tmp");
            Files.write(temporaryFile, content);
            Files.move(temporaryFile, targetPath);
            temporaryFile = null;

            String imageUrl = "/images/" + uniqueFileName;
            log.info("Saved product image successfully at {}", targetPath);

            return UploadImageResponse.builder()
                    .url(imageUrl)
                    .message("Upload ảnh thành công!")
                    .build();
        } catch (IOException ex) {
            log.error("Failed to store product image ({})", ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Không thể lưu file ảnh.");
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException ex) {
                    log.warn("Failed to remove incomplete product image ({})", ex.getClass().getSimpleName());
                }
            }
        }
    }

    private static void validateImage(byte[] content, String extension, String contentType) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalidImage();
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                boolean matches = switch (format) {
                    case "jpeg" -> Set.of(".jpg", ".jpeg").contains(extension) && contentType.equals("image/jpeg");
                    case "png" -> extension.equals(".png") && contentType.equals("image/png");
                    case "webp" -> extension.equals(".webp") && contentType.equals("image/webp");
                    default -> false;
                };
                if (!matches) throw invalidImage();
                checkImageDimensions(reader.getWidth(0), reader.getHeight(0));
                boolean[] warned = {false};
                reader.addIIOReadWarningListener((source, warning) -> warned[0] = true);
                BufferedImage image = reader.read(0);
                if (image == null) throw invalidImage();
                try {
                    if (warned[0]) throw invalidImage();
                    checkImageDimensions(image.getWidth(), image.getHeight());
                } finally {
                    image.flush();
                }
            } finally {
                reader.dispose();
            }
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalidImage();
        }
    }

    private static void checkImageDimensions(int width, int height) {
        if (width <= 0 || height <= 0 || width > MAX_IMAGE_DIMENSION || height > MAX_IMAGE_DIMENSION
                || (long) width * height > MAX_IMAGE_PIXELS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Ảnh vượt quá giới hạn 8192 pixel mỗi chiều hoặc 16 triệu pixel.");
        }
    }

    private static ResponseStatusException invalidImage() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nội dung file ảnh không hợp lệ hoặc bị hỏng.");
    }
}
