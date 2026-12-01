package com.campus.backend.service;

import com.campus.backend.dto.CaptchaResponse;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 图片验证码：服务端生成、服务端校验。
 *
 * <p>验证码保存在服务端内存中，前端只拿到 captchaId 与图片；
 * 校验成功后立即失效（一次性），连续输错达到上限也会失效，
 * 防止前端绕过或暴力枚举。</p>
 */
@Service
public class CaptchaService {

    private static final String CHARS =
            "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private static final int CODE_LENGTH = 4;
    private static final int IMAGE_WIDTH = 120;
    private static final int IMAGE_HEIGHT = 40;

    private static final long DEFAULT_TTL_MILLIS = 120_000L;
    private static final int MAX_FAILURES = 3;

    private final Map<String, CaptchaEntry> store =
            new ConcurrentHashMap<>();

    private final SecureRandom random = new SecureRandom();

    private final long ttlMillis;

    public CaptchaService() {
        this(DEFAULT_TTL_MILLIS);
    }

    /**
     * 允许测试指定有效期，业务代码使用默认构造器。
     */
    CaptchaService(long ttlMillis) {
        this.ttlMillis = ttlMillis;
    }

    /**
     * 生成新的验证码图片。
     */
    public CaptchaResponse generate() {

        removeExpired();

        String code = randomCode();

        String captchaId = UUID.randomUUID().toString();

        store.put(
                captchaId,
                new CaptchaEntry(
                        code,
                        System.currentTimeMillis() + ttlMillis
                )
        );

        return new CaptchaResponse(
                captchaId,
                "data:image/png;base64," + renderBase64(code)
        );
    }

    /**
     * 校验验证码。校验失败抛出 IllegalArgumentException，
     * 由全局异常处理器转换为 400 响应。
     *
     * @param captchaId   生成验证码时返回的标识
     * @param captchaCode 用户输入的验证码
     */
    public void validate(String captchaId, String captchaCode) {

        if (captchaId == null || captchaId.trim().isEmpty()) {
            throw new IllegalArgumentException("验证码标识不能为空");
        }

        if (captchaCode == null || captchaCode.trim().isEmpty()) {
            throw new IllegalArgumentException("请输入图片验证码");
        }

        CaptchaEntry entry = store.get(captchaId);

        if (entry == null) {
            throw new IllegalArgumentException(
                    "验证码已失效，请刷新后重试");
        }

        if (entry.expireAt < System.currentTimeMillis()) {
            store.remove(captchaId);
            throw new IllegalArgumentException(
                    "验证码已过期，请刷新后重试");
        }

        // 一次性使用：无论成功失败都先移除，成功即作废
        if (!entry.code.equalsIgnoreCase(captchaCode.trim())) {

            if (entry.failures.incrementAndGet() >= MAX_FAILURES) {
                store.remove(captchaId);
            }

            throw new IllegalArgumentException("图片验证码错误");
        }

        store.remove(captchaId);
    }

    private String randomCode() {

        StringBuilder builder = new StringBuilder(CODE_LENGTH);

        for (int i = 0; i < CODE_LENGTH; i++) {
            builder.append(
                    CHARS.charAt(random.nextInt(CHARS.length()))
            );
        }

        return builder.toString();
    }

    private String renderBase64(String code) {

        BufferedImage image = new BufferedImage(
                IMAGE_WIDTH,
                IMAGE_HEIGHT,
                BufferedImage.TYPE_INT_RGB
        );

        Graphics2D graphics = image.createGraphics();

        try {
            graphics.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            graphics.setColor(new Color(247, 249, 252));
            graphics.fillRect(0, 0, IMAGE_WIDTH, IMAGE_HEIGHT);

            // 干扰线
            for (int i = 0; i < 6; i++) {
                graphics.setColor(randomColor(150, 210));
                graphics.setStroke(new BasicStroke(1.2f));
                graphics.drawLine(
                        random.nextInt(IMAGE_WIDTH),
                        random.nextInt(IMAGE_HEIGHT),
                        random.nextInt(IMAGE_WIDTH),
                        random.nextInt(IMAGE_HEIGHT)
                );
            }

            // 噪点
            for (int i = 0; i < 40; i++) {
                graphics.setColor(randomColor(120, 200));
                graphics.fillRect(
                        random.nextInt(IMAGE_WIDTH),
                        random.nextInt(IMAGE_HEIGHT),
                        2,
                        2
                );
            }

            Font font = new Font("Arial", Font.BOLD, 26);

            for (int i = 0; i < code.length(); i++) {
                AffineTransform original =
                        graphics.getTransform();

                graphics.setFont(font);
                graphics.setColor(randomColor(20, 110));

                double angle = (random.nextDouble() - 0.5) * 0.5;

                graphics.rotate(
                        angle,
                        20 + i * 25,
                        IMAGE_HEIGHT / 2.0
                );

                graphics.drawString(
                        String.valueOf(code.charAt(i)),
                        12 + i * 26,
                        29
                );

                graphics.setTransform(original);
            }
        } finally {
            graphics.dispose();
        }

        try (ByteArrayOutputStream outputStream =
                     new ByteArrayOutputStream()) {

            ImageIO.write(image, "png", outputStream);

            return Base64.getEncoder()
                    .encodeToString(outputStream.toByteArray());

        } catch (IOException e) {
            throw new IllegalStateException("验证码图片生成失败", e);
        }
    }

    private Color randomColor(int min, int max) {

        int bound = max - min;

        return new Color(
                min + random.nextInt(bound),
                min + random.nextInt(bound),
                min + random.nextInt(bound)
        );
    }

    private void removeExpired() {

        long now = System.currentTimeMillis();

        Iterator<Map.Entry<String, CaptchaEntry>> iterator =
                store.entrySet().iterator();

        while (iterator.hasNext()) {
            if (iterator.next().getValue().expireAt < now) {
                iterator.remove();
            }
        }
    }

    private static final class CaptchaEntry {

        private final String code;
        private final long expireAt;
        private final AtomicInteger failures = new AtomicInteger();

        private CaptchaEntry(String code, long expireAt) {
            this.code = code;
            this.expireAt = expireAt;
        }
    }
}
