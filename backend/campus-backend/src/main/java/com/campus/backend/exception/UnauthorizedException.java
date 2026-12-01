package com.campus.backend.exception;

/**
 * 未认证异常：缺少登录凭证或凭证无效。
 * 统一映射为 HTTP 401。
 */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
