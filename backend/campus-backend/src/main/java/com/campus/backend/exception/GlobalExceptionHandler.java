package com.campus.backend.exception;

import io.jsonwebtoken.JwtException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全局异常处理：统一错误响应为
 * {"success": false, "message": "错误说明", "data": null}
 *
 * 状态码约定：
 * 400 参数校验失败 / 业务异常
 * 401 未认证、Token 无效
 * 403 权限不足
 * 404 资源不存在
 * 500 未预期系统异常（对外通用提示，内部保留日志）
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String SYSTEM_ERROR_MESSAGE = "系统繁忙，请稍后重试";

    // ==================== 400 参数校验 ====================

    /**
     * @Valid @RequestBody 校验失败
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex) {

        String message = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(FieldError::getDefaultMessage)
                .filter(this::hasText)
                .findFirst()
                .orElse("请求参数校验失败");

        return build(HttpStatus.BAD_REQUEST, message);
    }

    /**
     * 方法参数校验失败（@Validated + 参数约束）
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Map<String, Object>> handleHandlerMethodValidation(
            HandlerMethodValidationException ex) {

        String message = ex.getAllErrors()
                .stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .filter(this::hasText)
                .findFirst()
                .orElse("请求参数校验失败");

        return build(HttpStatus.BAD_REQUEST, message);
    }

    /**
     * 约束校验失败
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, Object>> handleConstraintViolation(
            ConstraintViolationException ex) {

        String message = ex.getConstraintViolations()
                .stream()
                .map(v -> v.getMessage())
                .filter(this::hasText)
                .findFirst()
                .orElse("请求参数校验失败");

        return build(HttpStatus.BAD_REQUEST, message);
    }

    /**
     * 请求体缺失或 JSON 格式错误
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleMessageNotReadable(
            HttpMessageNotReadableException ex) {

        return build(HttpStatus.BAD_REQUEST, "请求体缺失或格式错误");
    }

    /**
     * 缺少必填请求参数
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, Object>> handleMissingParameter(
            MissingServletRequestParameterException ex) {

        return build(HttpStatus.BAD_REQUEST,
                "缺少必要参数：" + ex.getParameterName());
    }

    /**
     * 请求参数类型不匹配
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex) {

        return build(HttpStatus.BAD_REQUEST,
                "参数格式错误：" + ex.getName());
    }

    // ==================== 401 未认证 ====================

    /**
     * 缺少必填请求头（当前项目唯一必填头为 Authorization）
     */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Map<String, Object>> handleMissingHeader(
            MissingRequestHeaderException ex) {

        return build(HttpStatus.UNAUTHORIZED, "请提供有效的登录凭证");
    }

    /**
     * JWT 解析失败：签名错误、格式错误、已过期等
     */
    @ExceptionHandler(JwtException.class)
    public ResponseEntity<Map<String, Object>> handleJwt(JwtException ex) {

        log.warn("JWT 校验失败: {}", ex.getMessage());

        return build(HttpStatus.UNAUTHORIZED, "登录凭证无效或已过期");
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<Map<String, Object>> handleUnauthorized(
            UnauthorizedException ex) {

        return build(HttpStatus.UNAUTHORIZED, messageOrDefault(
                ex.getMessage(), "请先登录"));
    }

    // ==================== 403 权限不足 ====================

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<Map<String, Object>> handleForbidden(
            ForbiddenException ex) {

        return build(HttpStatus.FORBIDDEN, messageOrDefault(
                ex.getMessage(), "无权执行该操作"));
    }

    // ==================== 404 资源不存在 ====================

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(
            NotFoundException ex) {

        return build(HttpStatus.NOT_FOUND, messageOrDefault(
                ex.getMessage(), "请求的资源不存在"));
    }

    // ==================== 400 业务异常 ====================

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> handleBusiness(
            BusinessException ex) {

        return build(HttpStatus.BAD_REQUEST, messageOrDefault(
                ex.getMessage(), "业务处理失败"));
    }

    /**
     * 现有代码中大量使用的 IllegalArgumentException，视为业务校验失败
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(
            IllegalArgumentException ex) {

        return build(HttpStatus.BAD_REQUEST, messageOrDefault(
                ex.getMessage(), "请求参数不合法"));
    }

    // ==================== 500 未预期异常 ====================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleException(Exception ex) {

        // 仅在后端日志保留完整堆栈，不返回给前端
        log.error("未捕获的系统异常", ex);

        return build(HttpStatus.INTERNAL_SERVER_ERROR, SYSTEM_ERROR_MESSAGE);
    }

    // ==================== 统一响应构造 ====================

    private ResponseEntity<Map<String, Object>> build(
            HttpStatus status, String message) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        body.put("data", null);

        return ResponseEntity.status(status).body(body);
    }

    private boolean hasText(String value) {

        return value != null && !value.isBlank();
    }

    private String messageOrDefault(String message, String defaultMessage) {

        return hasText(message) ? message : defaultMessage;
    }
}
