package com.campus.backend.exception;

/**
 * 业务异常：请求本身合法，但不满足业务规则。
 * 统一映射为 HTTP 400。
 */
public class BusinessException extends RuntimeException {

    public BusinessException(String message) {
        super(message);
    }
}
