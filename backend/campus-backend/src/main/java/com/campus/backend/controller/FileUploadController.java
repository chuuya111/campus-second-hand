package com.campus.backend.controller;

import com.campus.backend.service.FileUploadService;
import com.campus.backend.service.UserService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 图片上传接口。登录用户均可上传（商家申请人当前角色仍是 USER）。
 */
@RestController
@RequestMapping("/files")
public class FileUploadController {

    private final FileUploadService fileUploadService;
    private final UserService userService;

    public FileUploadController(
            FileUploadService fileUploadService,
            UserService userService) {

        this.fileUploadService = fileUploadService;
        this.userService = userService;
    }

    @PostMapping("/upload")
    public Map<String, Object> upload(
            @RequestHeader("Authorization") String authorization,
            @RequestParam("file") MultipartFile file) {

        // 校验登录态（未登录 401，账号异常 401）
        userService.getCurrentUser(authorization);

        String url = fileUploadService.store(file);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("url", url);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", "图片上传成功");
        result.put("data", data);

        return result;
    }
}
