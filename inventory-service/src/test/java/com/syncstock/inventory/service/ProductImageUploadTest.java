package com.syncstock.inventory.service;

import com.syncstock.inventory.repository.ProductRepository;
import com.syncstock.inventory.repository.StockTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.ArgumentMatchers.any;

class ProductImageUploadTest {
    @TempDir Path directory;
    ProductService service;

    @BeforeEach
    void setUp() {
        service = new ProductService(mock(ProductRepository.class), mock(StockTransactionRepository.class));
        ReflectionTestUtils.setField(service, "uploadDir", directory.toString());
    }

    @Test
    void rejectsFakeImagesForEveryAllowedExtension() throws Exception {
        for (String extension : new String[]{"jpg", "jpeg", "png", "webp"}) {
            rejects400(file(extension, "<script>alert(1)</script>".getBytes()));
        }
        assertEmpty();
    }

    @Test
    void rejectsCorruptImagesDespiteValidSignatures() throws Exception {
        byte[] png = encoded("png");
        byte[] jpeg = encoded("jpeg");
        rejects400(file("png", Arrays.copyOf(png, 35)));
        rejects400(file("jpg", Arrays.copyOf(jpeg, jpeg.length - 12)));
        byte[] webp = Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA");
        rejects400(file("webp", Arrays.copyOf(webp, 21)));
        assertEmpty();
    }

    @Test
    void rejectsContentThatDisagreesWithExtensionOrMime() throws Exception {
        rejects400(file("jpg", encoded("png")));
        rejects400(new MockMultipartFile("file", "photo.png", "image/jpeg", encoded("png")));
        assertEmpty();
    }

    @Test
    void rejectsOversizedDimensionsBeforeAllocatingDecodedPixels() throws Exception {
        for (int[] size : new int[][]{{8193, 1}, {1, 8193}, {4001, 4000}, {Integer.MAX_VALUE, Integer.MAX_VALUE}}) {
            byte[] png = pngWithDimensions(size[0], size[1]);
            var error = rejects400(file("png", png));
            assertTrue(error.getReason().contains("8192"));
        }
        assertEmpty();
    }

    @Test
    void enforcesActualByteLimitEvenIfMultipartMetadataUnderreports() throws Exception {
        var file = new MockMultipartFile("file", "photo.png", "image/png", new byte[5 * 1024 * 1024 + 1]) {
            @Override public long getSize() { return 1; }
        };
        assertTrue(rejects400(file).getReason().contains("5MB"));
        assertEmpty();
    }

    @Test
    void storageFailureReturnsGeneric500WithoutInternalPath() throws Exception {
        Path blocker = Files.writeString(directory.resolve("internal-private-location"), "existing data");
        ReflectionTestUtils.setField(service, "uploadDir", blocker.resolve("images").toString());
        var error = assertThrows(ResponseStatusException.class, () -> service.uploadProductImage(file("png", encoded("png"))));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, error.getStatusCode());
        assertEquals("Không thể lưu file ảnh.", error.getReason());
        assertNull(error.getCause());
        assertEquals("existing data", Files.readString(blocker));
        try (var files = Files.list(directory)) { assertEquals(1, files.count()); }
    }

    @Test
    void streamReadFailureDoesNotExposeIOExceptionMessage() throws Exception {
        var file = new MockMultipartFile("file", "photo.png", "image/png", new byte[]{1}) {
            @Override public java.io.InputStream getInputStream() throws IOException {
                throw new IOException("private storage details");
            }
        };
        assertEquals("Không thể đọc file ảnh.", rejects400(file).getReason());
        assertEmpty();
    }

    @Test
    void writeFailureRemovesOnlyItsOwnIncompleteFile() throws Exception {
        Path existing = Files.writeString(directory.resolve("existing-image.png"), "keep this file");
        byte[] png = encoded("png");
        try (var files = mockStatic(Files.class, CALLS_REAL_METHODS)) {
            files.when(() -> Files.write(any(Path.class), any(byte[].class))).thenAnswer(call -> {
                try (var output = Files.newOutputStream(call.getArgument(0))) { output.write(1); }
                throw new IOException("private disk failure details");
            });
            var error = assertThrows(ResponseStatusException.class, () -> service.uploadProductImage(file("png", png)));
            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, error.getStatusCode());
            assertEquals("Không thể lưu file ảnh.", error.getReason());
        }
        assertEquals("keep this file", Files.readString(existing));
        try (var files = Files.list(directory)) { assertEquals(1, files.count()); }
    }

    @Test
    void acceptsJpegJpgAndPngAndPreservesSuccessContractAndBytes() throws Exception {
        for (String extension : new String[]{"jpg", "jpeg", "png"}) {
            byte[] bytes = encoded(extension.equals("jpg") ? "jpeg" : extension);
            assertStored(extension, bytes);
        }
    }

    @Test
    void acceptsLossyAndLosslessWebpUsingApprovedImageIoPlugin() throws Exception {
        // A minimal 1x1 VP8L image: RIFF/WEBP container with a constant-color pixel.
        byte[] bytes = Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");
        assertTrue(ImageIO.getImageReadersByFormatName("webp").hasNext());
        assertNotNull(ImageIO.read(new ByteArrayInputStream(bytes)));
        assertStored("webp", bytes);
        byte[] lossy = Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA");
        assertNotNull(ImageIO.read(new ByteArrayInputStream(lossy)));
        assertStored("webp", lossy);
    }

    private void assertStored(String extension, byte[] bytes) throws Exception {
        var response = service.uploadProductImage(file(extension, bytes));
        assertEquals("Upload ảnh thành công!", response.getMessage());
        assertTrue(response.getUrl().matches("/images/[0-9a-f]{32}\\." + extension));
        Path stored = directory.resolve(response.getUrl().substring("/images/".length()));
        assertArrayEquals(bytes, Files.readAllBytes(stored));
        assertNotNull(ImageIO.read(stored.toFile()));
    }

    private ResponseStatusException rejects400(MockMultipartFile file) {
        var error = assertThrows(ResponseStatusException.class, () -> service.uploadProductImage(file));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        return error;
    }

    private void assertEmpty() throws IOException {
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }

    private static MockMultipartFile file(String extension, byte[] bytes) {
        String mime = extension.equals("jpg") || extension.equals("jpeg") ? "image/jpeg" : "image/" + extension;
        return new MockMultipartFile("file", "photo." + extension, mime, bytes);
    }

    private static byte[] encoded(String format) throws IOException {
        var output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), format, output));
        return output.toByteArray();
    }

    private static byte[] pngWithDimensions(int width, int height) throws IOException {
        byte[] bytes = encoded("png");
        var dimensions = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(dimensions)) { out.writeInt(width); out.writeInt(height); }
        System.arraycopy(dimensions.toByteArray(), 0, bytes, 16, 8);
        CRC32 crc = new CRC32();
        crc.update(bytes, 12, 17);
        java.nio.ByteBuffer.wrap(bytes, 29, 4).putInt((int) crc.getValue());
        return bytes;
    }
}
