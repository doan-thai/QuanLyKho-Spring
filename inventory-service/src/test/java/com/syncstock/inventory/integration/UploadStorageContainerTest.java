package com.syncstock.inventory.integration;

import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.Volume;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class UploadStorageContainerTest {
    @Test
    void nonRootOwnerCanWriteAndRecreatedContainerRetainsImagesWithRestrictedPermissions() throws Exception {
        // Build only the actual runtime stage, with an inert JAR: no app/DB deployment or .env access.
        Path module = Path.of("").toAbsolutePath();
        String dockerfile = Files.readString(module.resolve("Dockerfile"));
        String runtime = dockerfile.substring(dockerfile.indexOf("FROM eclipse-temurin:21-jre-alpine"))
                .replace("FROM eclipse-temurin:21-jre-alpine",
                        "FROM eclipse-temurin@sha256:82cf3d9ccbe1ed46252008d51b2f2329e6b9e8a2f4394c4bebefc3ea7f4b1372")
                .replace("COPY --from=builder /app/inventory-service/target/inventory-service-*.jar app.jar",
                        "COPY app.jar app.jar");
        var image = new ImageFromDockerfile()
                .withFileFromString("Dockerfile", runtime)
                .withFileFromString("app.jar", "storage-test-only");
        String volume = "syncstock-upload-test-" + UUID.randomUUID();
        DockerClientFactory.instance().client().createVolumeCmd().withName(volume)
                .withLabels(Map.of("syncstock.purpose", "upload-regression-test")).exec();
        // Retain the isolated test volume: project policy forbids deleting volumes.
        System.out.println("Retained upload regression volume: " + volume);
        try (var first = container(image, volume)) {
            first.start();
            assertEquals("appuser", exec(first, "id -un").trim());
            assertNotEquals("0", exec(first, "id -u").trim());
            assertEquals("700:appuser:appgroup", exec(first, "stat -c '%a:%U:%G' /app/uploads/images").trim());
            assertEquals("600", exec(first, "stat -c '%a' /app/uploads/images/probe.png").trim());
            assertEquals(0, first.execInContainer("sh", "-c", "test ! -w /app && test ! -w /app/app.jar").getExitCode());
            // Model the previous image's world-writable volume before recreation.
            exec(first, "chmod 777 /app/uploads /app/uploads/images");
        }
        try (var second = container(image, volume)) {
            second.start();
            assertEquals("image-bytes", exec(second, "cat /app/uploads/images/probe.png").trim());
            assertEquals("700", exec(second, "stat -c '%a' /app/uploads").trim());
            assertEquals("700", exec(second, "stat -c '%a' /app/uploads/images").trim());
            assertEquals("2", exec(second, "wc -l < /app/uploads/images/starts").trim());
            assertEquals(0, second.execInContainer("sh", "-c", "test -r /app/uploads/images/probe.png && test -w /app/uploads/images/probe.png").getExitCode());
        }
        String compose = Files.readString(module.getParent().resolve("docker-compose.yml"));
        String inventory = compose.substring(compose.indexOf("  inventory-service:"), compose.indexOf("  supplier-service:"));
        assertTrue(inventory.contains("uploads_data:/app/uploads"));
        assertTrue(inventory.contains("UPLOAD_DIR=uploads/images"));
    }

    private static GenericContainer<?> container(ImageFromDockerfile image, String volume) {
        return new GenericContainer<>(image)
                .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                        .withBinds(new Bind(volume, new Volume("/app/uploads"))))
                .withCommand("sh", "-c", "test -f /app/uploads/images/probe.png || printf image-bytes > /app/uploads/images/probe.png; "
                        + "echo start >> /app/uploads/images/starts; echo storage-ready; exec sleep 300")
                .waitingFor(Wait.forLogMessage(".*storage-ready.*", 1))
                .withStartupTimeout(Duration.ofMinutes(2));
    }

    private static String exec(GenericContainer<?> container, String command) throws Exception {
        var result = container.execInContainer("sh", "-c", command);
        assertEquals(0, result.getExitCode(), result.getStderr());
        return result.getStdout();
    }
}
