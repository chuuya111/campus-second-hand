package com.campus.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 图片文件上传。
 *
 * <p>只接受真实图片文件，文件名由服务端随机生成，
 * 不使用用户提交的文件名，避免路径穿越与伪造扩展名。</p>
 */
@Service
public class FileUploadService {

    private static final long MAX_SIZE_BYTES = 2 * 1024 * 1024L;

    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of("jpg", "jpeg", "png", "gif", "webp");

    private static final Set<String> ALLOWED_CONTENT_TYPES =
            Set.of(
                    "image/jpeg",
                    "image/png",
                    "image/gif",
                    "image/webp"
            );

    private final Path uploadRoot;

    public FileUploadService(
            @Value("${app.upload.dir:uploads}") String uploadDir) {

        this.uploadRoot = Paths.get(uploadDir)
                .toAbsolutePath()
                .normalize();
    }

    /**
     * 保存图片，返回可直接访问的 /uploads/xxx 地址。
     */
    public String store(MultipartFile file) {

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的图片");
        }

        if (file.getSize() > MAX_SIZE_BYTES) {
            throw new IllegalArgumentException("图片大小不能超过2MB");
        }

        String contentType = file.getContentType();

        if (contentType == null
                || !ALLOWED_CONTENT_TYPES.contains(
                        contentType.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException(
                    "只支持 JPG、PNG、GIF、WEBP 格式的图片"
            );
        }

        String extension = extensionOf(file.getOriginalFilename());

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException(
                    "只支持 JPG、PNG、GIF、WEBP 格式的图片"
            );
        }

        if (!isRealImage(file)) {
            throw new IllegalArgumentException("上传的文件不是有效图片");
        }

        String fileName = UUID.randomUUID()
                .toString()
                .replace("-", "")
                + "." + extension;

        try {
            Files.createDirectories(uploadRoot);

            Path target = uploadRoot.resolve(fileName)
                    .normalize();

            if (!target.startsWith(uploadRoot)) {
                throw new IllegalArgumentException("非法的文件路径");
            }

            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(
                        inputStream,
                        target,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }

            return "/uploads/" + fileName;

        } catch (IOException e) {
            throw new IllegalStateException("图片保存失败，请稍后重试", e);
        }
    }

    /**
     * 判断地址是否为本服务上传接口生成的真实文件。
     */
    public boolean isUploadedFile(String url) {

        if (url == null || !url.startsWith("/uploads/")) {
            return false;
        }

        return Files.isRegularFile(resolve(url));
    }

    private Path resolve(String url) {

        String fileName = url.substring("/uploads/".length());

        // 只允许单层文件名，阻止 ../ 等路径穿越
        if (fileName.isEmpty()
                || fileName.contains("/")
                || fileName.contains("\\")
                || fileName.contains("..")) {
            return uploadRoot.resolve("__invalid__");
        }

        return uploadRoot.resolve(fileName).normalize();
    }

    private String extensionOf(String originalFilename) {

        if (originalFilename == null) {
            return "";
        }

        int dot = originalFilename.lastIndexOf('.');

        if (dot < 0 || dot == originalFilename.length() - 1) {
            return "";
        }

        return originalFilename.substring(dot + 1)
                .toLowerCase(Locale.ROOT);
    }

    private boolean isRealImage(MultipartFile file) {

        try (InputStream inputStream = file.getInputStream()) {

            BufferedImage image = ImageIO.read(inputStream);

            return image != null
                    && image.getWidth() > 0
                    && image.getHeight() > 0;

        } catch (IOException e) {
            return false;
        }
    }
}
