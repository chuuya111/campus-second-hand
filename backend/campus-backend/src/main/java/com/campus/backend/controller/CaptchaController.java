package com.campus.backend.controller;

import com.campus.backend.dto.CaptchaResponse;
import com.campus.backend.service.CaptchaService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 图片验证码接口（无需登录）。
 */
@RestController
@RequestMapping("/captcha")
public class CaptchaController {

    private final CaptchaService captchaService;

    public CaptchaController(CaptchaService captchaService) {
        this.captchaService = captchaService;
    }

    @GetMapping
    public Map<String, Object> getCaptcha() {

        CaptchaResponse captcha = captchaService.generate();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", "获取验证码成功");
        result.put("data", captcha);

        return result;
    }
}
