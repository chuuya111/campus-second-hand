package com.campus.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 图片验证码响应。
 */
@Data
@AllArgsConstructor
public class CaptchaResponse {

    /** 验证码标识，注册时原样回传 */
    private String captchaId;

    /** PNG 图片，data:image/png;base64,... 形式，可直接用于 img src */
    private String imageBase64;
}
