package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_user")
public class User {

    // 用户ID
    @TableId(type = IdType.AUTO)
    private Long id;

    // 用户名
    private String username;

    // 密码：不允许直接返回给前端
    @JsonIgnore
    private String password;

    // 真实姓名
    private String realName;

    // 手机号
    private String phone;

    // 邮箱
    private String email;

    // 头像
    private String avatar;

    // 所在城市
    private String city;

    // 性别：男/女/保密
    private String gender;

    // 银行账号（16位）
    private String bankAccount;

    // 角色：USER、MERCHANT、ADMIN 等
    private String role;

    // 状态：PENDING、ACTIVE 等
    private String status;

    // 创建时间
    private LocalDateTime createdAt;

    // 更新时间
    private LocalDateTime updatedAt;
}