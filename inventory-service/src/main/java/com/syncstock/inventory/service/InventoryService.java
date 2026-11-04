package com.syncstock.inventory.service;

import com.syncstock.common.time.BusinessTime;
import com.syncstock.inventory.client.SupplierClient;
import com.syncstock.inventory.dto.ExportRequest;
import com.syncstock.inventory.dto.ImportRequest;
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
import com.syncstock.inventory.event.ImportCompletedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import com.syncstock.inventory.dto.PagedResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Function;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryService {

    private final ProductRepository productRepository;
    private final ImportReceiptRepository importReceiptRepository;
    private final ExportReceiptRepository exportReceiptRepository;
    private final StockTransactionRepository stockTransactionRepository;
    private final ImportOutbox outbox;
    private final ApplicationEventPublisher eventPublisher;
    private final PlatformTransactionManager transactionManager;
    private final ReceiptIdempotencyService idempotencyService;
    private final SupplierClient supplierClient;

    @Transactional(readOnly = true)
    public PagedResult<StockItemResponse> getStockOverview(int pageNumber, int pageSize) {
        int safePage = Math.max(1, pageNumber);
        int safeSize = Math.clamp(pageSize, 1, 500);
        Pageable pageable = PageRequest.of(safePage - 1, safeSize);
        Page<Product> page = productRepository.findAllByOrderByIdAsc(pageable);

        List<StockItemResponse> items = page.getContent().stream()
                .map(p -> StockItemResponse.builder()
                        .id(p.getId())
                        .name(p.getName())
                        .sku(p.getSku())
                        .category(p.getCategory())
                        .unit(p.getUnit())
                        .stock(p.getStock())
                        .minStock(p.getMinStock())
                        .imageUrl(p.getImageUrl())
                        .isLowStock(p.getStock() < p.getMinStock())
                        .build())
                .collect(Collectors.toList());

        return PagedResult.<StockItemResponse>builder()
                .totalRecords(page.getTotalElements())
                .pageNumber(safePage)
                .pageSize(safeSize)
                .totalPages(page.getTotalPages())
                .data(items)
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResult<StockItemResponse> getStockOverview() {
        return getStockOverview(1, 100);
    }

    @Transactional(readOnly = true)
    public PagedResult<StockTransactionResponse> getTransactionHistory(int pageNumber, int pageSize) {
        return getTransactionHistory(pageNumber, pageSize, null, null, null);
    }

    @Transactional(readOnly = true)
    public PagedResult<StockTransactionResponse> getTransactionHistory(int pageNumber, int pageSize,
            LocalDateTime from, LocalDateTime to, String type) {
        int safePage = Math.max(1, pageNumber);
        int safeLimit = Math.clamp(pageSize, 1, 1000);
        Pageable pageable = PageRequest.of(safePage - 1, safeLimit);
        Page<StockTransactionResponse> page = from == null && to == null && type == null
                ? stockTransactionRepository.findTransactionHistoryPage(pageable)
                : stockTransactionRepository.findFilteredHistory(from, to, type, pageable);

        return PagedResult.<StockTransactionResponse>builder()
                .totalRecords(page.getTotalElements())
                .pageNumber(safePage)
                .pageSize(safeLimit)
                .totalPages(page.getTotalPages())
                .data(page.getContent())
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResult<StockTransactionResponse> getTransactionHistory(int limit) {
        return getTransactionHistory(1, limit);
    }

    public ReceiptResponse importStock(ImportRequest request, Integer userId, String key) {
        requireNoImportTransaction();
        var completed = idempotencyService.findCompleted(userId, "IMPORT", key, request);
        if (completed.isPresent()) return completed.get();
        validateImport(request);
        var supplier = supplierClient.requireActive(request.getSupplierId());
        return createIdempotentReceipt(request, userId, key, "IMPORT", request.getCode(), "PN",
                "uk_import_receipts_code", code -> importStockInTransaction(request, code, supplier.name()));
    }

    public ReceiptResponse exportStock(ExportRequest request, Integer userId, String key) {
        return createIdempotentReceipt(request, userId, key, "EXPORT", request.getCode(), "PX",
                "uk_export_receipts_code", code -> exportStockInTransaction(request, code));
    }

    private ReceiptResponse createIdempotentReceipt(Object request, Integer userId, String key,
            String operation, String suppliedCode, String prefix, String constraint,
            Function<String, ReceiptResponse> work) {
        boolean generated = suppliedCode == null || suppliedCode.isBlank();
        for (int attempt = 0; ; attempt++) {
            String code = generated ? generateReceiptCode(prefix) : suppliedCode.trim();
            try {
                return idempotencyService.execute(userId, operation, key, request, () -> work.apply(code));
            } catch (DataIntegrityViolationException ex) {
                if (!isReceiptCodeCollision(ex, constraint)) throw ex;
                if (!generated) throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Mã phiếu đã tồn tại. Vui lòng chọn mã khác.");
                if (attempt == 3) throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể tạo mã phiếu duy nhất sau 3 lần thử lại. Vui lòng thử lại.");
            }
        }
    }

    public ReceiptResponse importStock(ImportRequest request) {
        requireNoImportTransaction();
        validateImport(request);
        var supplier = supplierClient.requireActive(request.getSupplierId());
        return createReceipt(request.getCode(), "PN", "uk_import_receipts_code",
                code -> importStockInTransaction(request, code, supplier.name()));
    }

    private void requireNoImportTransaction() {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Import supplier validation must precede the database transaction");
        }
    }

    private void validateImport(ImportRequest request) {
        if (request.getSupplierId() == null || request.getSupplierId() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nhà cung cấp là bắt buộc và phải có ID dương");
        }
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách sản phẩm nhập kho không được để trống");
        }
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal max = new BigDecimal("9999999999999999.99");
        for (StockItemRequest item : request.getItems()) {
            if (item == null || item.getProductId() == null || item.getProductId() <= 0
                    || item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sản phẩm và số lượng nhập kho phải hợp lệ");
            }
            BigDecimal price = item.getPrice();
            if (price == null || price.signum() < 0 || price.scale() > 2 || price.compareTo(max) > 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Giá nhập là bắt buộc, không âm, tối đa 16 chữ số nguyên và 2 chữ số thập phân");
            }
            total = total.add(price.multiply(BigDecimal.valueOf(item.getQuantity())));
        }
        if (total.compareTo(max) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tổng tiền phiếu nhập vượt giới hạn DECIMAL(18,2)");
        }
    }

    private ReceiptResponse importStockInTransaction(ImportRequest request, String ticketCode, String supplierName) {

        LocalDateTime receiptDate = BusinessTime.now();
        ImportReceipt receipt = ImportReceipt.builder()
                .code(ticketCode.trim())
                .note(request.getNote() != null ? request.getNote().trim() : "")
                .supplierId(request.getSupplierId())
                .supplierNameSnapshot(supplierName)
                .importDate(receiptDate)
                .build();

        receipt = importReceiptRepository.save(receipt);

        int lineNumber = 0;
        for (StockItemRequest item : request.getItems()) {
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng nhập kho phải lớn hơn 0");
            }

            Product product = productRepository.findById(item.getProductId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy sản phẩm với ID: " + item.getProductId()));

            product.setStock(product.getStock() + item.getQuantity());
            productRepository.save(product);

            BigDecimal unitPrice = item.getPrice();

            String note = (request.getNote() != null && !request.getNote().isBlank())
                    ? "Nhập theo phiếu " + receipt.getId() + " - " + request.getNote().trim()
                    : "Nhập theo phiếu " + receipt.getId();

            StockTransaction transaction = StockTransaction.builder()
                    .importReceiptId(receipt.getId())
                    .lineNumber(++lineNumber)
                    .productId(item.getProductId())
                    .transactionType("IMPORT")
                    .quantity(item.getQuantity())
                    .unitPrice(unitPrice)
                    .supplierId(request.getSupplierId())
                    .transactionDate(receiptDate)
                    .note(note)
                    .build();

            stockTransactionRepository.save(transaction);
        }

        log.info("Successfully processed import receipt #{} (code: {}) with {} items.", receipt.getId(), receipt.getCode(), request.getItems().size());

        // Persist the event before commit in the same transaction as receipt and stock.
        if (request.getSupplierId() != null) {
            BigDecimal totalAmount = request.getItems().stream()
                    .map(item -> {
                        return item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
                    })
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            ImportCompletedEvent event = ImportCompletedEvent.builder()
                    .receiptId(receipt.getId())
                    .supplierId(request.getSupplierId())
                    .totalImportAmount(totalAmount)
                    .importDate(receipt.getImportDate())
                    .build();

            eventPublisher.publishEvent(event);
        }

        return ReceiptResponse.builder()
                .message("Nhập kho thành công!")
                .receiptId(receipt.getId())
                .code(receipt.getCode())
                .date(receiptDate)
                .build();
    }

    public ReceiptResponse exportStock(ExportRequest request) {
        return createReceipt(request.getCode(), "PX", "uk_export_receipts_code",
                code -> exportStockInTransaction(request, code));
    }

    private ReceiptResponse exportStockInTransaction(ExportRequest request, String ticketCode) {
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách sản phẩm xuất kho không được để trống");
        }

        String exportReason = (request.getReason() != null && !request.getReason().isBlank())
                ? request.getReason().trim()
                : (request.getNote() != null ? request.getNote().trim() : "");

        LocalDateTime receiptDate = BusinessTime.now();
        ExportReceipt receipt = ExportReceipt.builder()
                .code(ticketCode.trim())
                .reason(!exportReason.isBlank() ? exportReason : "Xuất kho")
                .exportDate(receiptDate)
                .build();

        receipt = exportReceiptRepository.save(receipt);

        int lineNumber = 0;
        for (StockItemRequest item : request.getItems()) {
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng xuất kho phải lớn hơn 0");
            }

            Product product = productRepository.findById(item.getProductId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy sản phẩm với ID: " + item.getProductId()));

            // Check stock and throw 400 Bad Request to rollback if insufficient stock
            if (product.getStock() < item.getQuantity()) {
                String errorMsg = String.format("Không đủ hàng: '%s'. Tồn: %d, Yêu cầu: %d.",
                        product.getName(), product.getStock(), item.getQuantity());
                log.warn("Export rejected: {}", errorMsg);
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, errorMsg);
            }

            product.setStock(product.getStock() - item.getQuantity());
            productRepository.save(product);

            BigDecimal unitPrice = item.getPrice() != null && item.getPrice().compareTo(BigDecimal.ZERO) >= 0
                    ? item.getPrice()
                    : BigDecimal.ZERO;

            String note = !exportReason.isBlank()
                    ? "Xuất theo phiếu " + receipt.getId() + " - " + exportReason
                    : "Xuất theo phiếu " + receipt.getId();

            StockTransaction transaction = StockTransaction.builder()
                    .exportReceiptId(receipt.getId())
                    .lineNumber(++lineNumber)
                    .productId(item.getProductId())
                    .transactionType("EXPORT")
                    .quantity(item.getQuantity())
                    .unitPrice(unitPrice)
                    .supplierId(null)
                    .transactionDate(receiptDate)
                    .note(note)
                    .build();

            stockTransactionRepository.save(transaction);
        }

        log.info("Successfully processed export receipt #{} (code: {}) with {} items.", receipt.getId(), receipt.getCode(), request.getItems().size());

        return ReceiptResponse.builder()
                .message("Xuất kho thành công!")
                .receiptId(receipt.getId())
                .code(receipt.getCode())
                .date(receiptDate)
                .build();
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void handleImportCompletedEvent(ImportCompletedEvent event) {
        outbox.append(event);
    }

    private ReceiptResponse createReceipt(String suppliedCode, String prefix, String constraint,
                                          Function<String, ReceiptResponse> work) {
        boolean generated = suppliedCode == null || suppliedCode.isBlank();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(generated ? TransactionDefinition.PROPAGATION_REQUIRES_NEW
                : TransactionDefinition.PROPAGATION_REQUIRED);
        for (int attempt = 0; attempt <= 3; attempt++) {
            String code = generated ? generateReceiptCode(prefix) : suppliedCode.trim();
            try {
                return transaction.execute(status -> work.apply(code));
            } catch (DataIntegrityViolationException ex) {
                if (!isReceiptCodeCollision(ex, constraint)) {
                    throw ex;
                }
                // Generated codes use a new transaction; execute() finishes rollback before retrying.
                if (!generated) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Mã phiếu đã tồn tại. Vui lòng chọn mã khác.");
                }
                if (attempt == 3) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Không thể tạo mã phiếu duy nhất sau 3 lần thử lại. Vui lòng thử lại.");
                }
            }
        }
        throw new IllegalStateException("Receipt retry loop exhausted");
    }

    private boolean isReceiptCodeCollision(Throwable error, String constraint) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && violation.getConstraintName() != null) {
                String name = violation.getConstraintName().replace("`", "");
                String simpleName = name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
                if (name.equalsIgnoreCase(constraint)
                        || name.toLowerCase(java.util.Locale.ROOT).endsWith("." + constraint)
                        || ("23505".equals(violation.getSQLState())
                            && simpleName.matches(java.util.regex.Pattern.quote(constraint) + "_index_[0-9a-f]+"))) {
                    return true;
                }
            }
        }
        return false;
    }

    String generateReceiptCode(String prefix) {
        String timestamp = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").format(BusinessTime.now());
        int randomPart = ThreadLocalRandom.current().nextInt(100, 1000);
        return prefix + "-" + timestamp + "-" + randomPart;
    }
}
