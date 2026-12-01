package com.campus.backend.exception;

/**
 * 权限不足异常：已登录但无权执行该操作。
 * 统一映射为 HTTP 403。
 */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
