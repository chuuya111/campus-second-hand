package com.campus.backend.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 图片上传单元测试：使用临时目录，不连接数据库。
 */
class FileUploadServiceTest {

    @TempDir
    Path tempDir;

    private FileUploadService service;

    @BeforeEach
    void setUp() {
        service = new FileUploadService(tempDir.toString());
    }

    @Test
    void shouldStoreRealPngAndReturnUrl() throws Exception {

        MockMultipartFile file = new MockMultipartFile(
                "file", "photo.png", "image/png", pngBytes());

        String url = service.store(file);

        assertTrue(url.startsWith("/uploads/"));
        assertTrue(url.endsWith(".png"));
        assertTrue(service.isUploadedFile(url));
        assertTrue(Files.isRegularFile(
                tempDir.resolve(url.substring("/uploads/".length()))));
    }

    @Test
    void shouldNotUseClientFileName() throws Exception {

        MockMultipartFile file = new MockMultipartFile(
                "file", "../../evil.png", "image/png", pngBytes());

        String url = service.store(file);

        assertFalse(url.contains(".."));
        assertNotEquals("/uploads/evil.png", url);
    }

    @Test
    void shouldRejectOversizeFile() {

        MockMultipartFile file = new MockMultipartFile(
                "file", "big.png", "image/png",
                new byte[2 * 1024 * 1024 + 1]);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service.store(file));

        assertTrue(exception.getMessage().contains("2MB"));
    }

    @Test
    void shouldRejectNonImageContentType() {

        MockMultipartFile file = new MockMultipartFile(
                "file", "photo.png", "text/plain", new byte[]{1, 2, 3});

        assertThrows(IllegalArgumentException.class,
                () -> service.store(file));
    }

    @Test
    void shouldRejectFakeImageContent() {

        MockMultipartFile file = new MockMultipartFile(
                "file", "fake.png", "image/png",
                "not an image".getBytes());

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service.store(file));

        assertTrue(exception.getMessage().contains("不是有效图片"));
    }

    @Test
    void shouldRejectExternalOrTraversalUrl() {

        assertFalse(service.isUploadedFile(
                "https://example.com/a.png"));
        assertFalse(service.isUploadedFile(
                "/uploads/../../etc/passwd"));
        assertFalse(service.isUploadedFile(
                "/uploads/not-exists.png"));
    }

    private byte[] pngBytes() throws Exception {

        BufferedImage image =
                new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);

        ByteArrayOutputStream outputStream =
                new ByteArrayOutputStream();

        ImageIO.write(image, "png", outputStream);

        return outputStream.toByteArray();
    }
}
