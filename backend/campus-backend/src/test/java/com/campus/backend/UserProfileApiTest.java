package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用户个人资料接口与用户查询权限测试
 * 使用独立测试账号，测试结束后删除，不触碰真实业务数据
 */
@SpringBootTest
@ActiveProfiles("test")
class UserProfileApiTest {

    private static final String USERNAME = "s43_user";
    private static final String ADMIN_USERNAME = "s43_admin";
    private static final String OTHER_USERNAME = "s43_other";

    private static final String PASSWORD = "Test123456";
    private static final String NEW_PASSWORD = "NewPass654321";

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private User user;
    private User admin;
    private User other;

    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUp() {

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanTestUsers();

        user = createUser(USERNAME, "USER", "ACTIVE", "普通用户");
        admin = createUser(ADMIN_USERNAME, "ADMIN", "ACTIVE", "管理员");
        other = createUser(OTHER_USERNAME, "USER", "ACTIVE", "其他用户");

        userToken = jwtUtil.generateToken(user.getId(), user.getUsername());
        adminToken = jwtUtil.generateToken(admin.getId(), admin.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestUsers();
    }

    // ==================== 个人资料查询 ====================

    @Test
    void shouldReturn401WhenGetMeWithoutToken() throws Exception {

        mockMvc.perform(get("/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturnOwnProfileWhenGetMe() throws Exception {

        mockMvc.perform(get("/users/me")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id")
                        .value(user.getId().intValue()))
                .andExpect(jsonPath("$.data.username").value(USERNAME))
                .andExpect(jsonPath("$.data.realName").value("普通用户"))
                .andExpect(jsonPath("$.data.phone").value("13800000001"))
                .andExpect(jsonPath("$.data.role").value("USER"));
    }

    @Test
    void shouldNotExposePasswordInProfile() throws Exception {

        MvcResult result = mockMvc.perform(get("/users/me")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.password").doesNotExist())
                .andReturn();

        String body = result.getResponse().getContentAsString();

        assertFalse(body.contains("password"), "响应不应包含 password 字段");
        assertFalse(body.contains("$2a$"), "响应不应包含密码摘要");
    }

    // ==================== 个人资料修改 ====================

    @Test
    void shouldReturn401WhenUpdateMeWithoutToken() throws Exception {

        mockMvc.perform(put("/users/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"新名字\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldUpdateWhitelistedFields() throws Exception {

        mockMvc.perform(put("/users/me")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"更新姓名\","
                                + "\"phone\":\"13900000002\","
                                + "\"email\":\"updated@test.com\","
                                + "\"avatar\":\"https://example.com/a.png\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("资料修改成功"))
                .andExpect(jsonPath("$.data.realName").value("更新姓名"))
                .andExpect(jsonPath("$.data.phone").value("13900000002"))
                .andExpect(jsonPath("$.data.email").value("updated@test.com"))
                .andExpect(jsonPath("$.data.avatar")
                        .value("https://example.com/a.png"));

        User updated = userMapper.selectById(user.getId());

        assertEquals("更新姓名", updated.getRealName());
        assertEquals("13900000002", updated.getPhone());
        assertEquals("updated@test.com", updated.getEmail());
        assertEquals("https://example.com/a.png", updated.getAvatar());
    }

    @Test
    void shouldIgnoreSensitiveFieldsInUpdateRequest() throws Exception {

        String oldPasswordHash = userMapper.selectById(user.getId())
                .getPassword();

        mockMvc.perform(put("/users/me")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":999999,"
                                + "\"username\":\"hacked_user\","
                                + "\"role\":\"ADMIN\","
                                + "\"status\":\"REJECTED\","
                                + "\"password\":\"hacked123\","
                                + "\"realName\":\"合法修改\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id")
                        .value(user.getId().intValue()))
                .andExpect(jsonPath("$.data.username").value(USERNAME))
                .andExpect(jsonPath("$.data.role").value("USER"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.realName").value("合法修改"));

        User current = userMapper.selectById(user.getId());

        assertEquals(USERNAME, current.getUsername());
        assertEquals("USER", current.getRole());
        assertEquals("ACTIVE", current.getStatus());
        assertEquals(oldPasswordHash, current.getPassword());
        assertEquals("合法修改", current.getRealName());
    }

    @Test
    void shouldNotModifyOtherUserProfile() throws Exception {

        mockMvc.perform(put("/users/me")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":" + other.getId() + ","
                                + "\"realName\":\"被篡改\"}"))
                .andExpect(status().isOk());

        User otherUser = userMapper.selectById(other.getId());

        assertEquals("其他用户", otherUser.getRealName(),
                "其他用户资料不应被修改");
    }

    @Test
    void shouldRejectInvalidPhoneWhenUpdateMe() throws Exception {

        mockMvc.perform(put("/users/me")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"12345\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("手机号格式不正确"));
    }

    // ==================== 修改密码 ====================

    @Test
    void shouldReturn401WhenChangePasswordWithoutToken() throws Exception {

        mockMvc.perform(put("/users/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"Test123456\","
                                + "\"newPassword\":\"NewPass654321\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldRejectWrongOldPassword() throws Exception {

        String oldHash = userMapper.selectById(user.getId()).getPassword();

        mockMvc.perform(put("/users/me/password")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"WrongPassword1\","
                                + "\"newPassword\":\"NewPass654321\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("旧密码不正确"));

        assertEquals(oldHash,
                userMapper.selectById(user.getId()).getPassword());
    }

    @Test
    void shouldChangePasswordAndStoreBcryptHash() throws Exception {

        mockMvc.perform(put("/users/me/password")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"" + PASSWORD + "\","
                                + "\"newPassword\":\"" + NEW_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("密码修改成功"));

        String stored = userMapper.selectById(user.getId()).getPassword();

        assertNotEquals(NEW_PASSWORD, stored, "数据库不能保存明文密码");
        assertTrue(stored.startsWith("$2"),
                "密码应为 BCrypt 密文，实际为：" + stored);
        assertTrue(ENCODER.matches(NEW_PASSWORD, stored),
                "新密码应能通过 BCrypt 校验");
    }

    @Test
    void shouldLoginWithNewPasswordAndFailWithOld() throws Exception {

        mockMvc.perform(put("/users/me/password")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"" + PASSWORD + "\","
                                + "\"newPassword\":\"" + NEW_PASSWORD + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\","
                                + "\"password\":\"" + NEW_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        mockMvc.perform(post("/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\","
                                + "\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("用户名或密码错误"));
    }

    // ==================== 原用户查询接口 ====================

    @Test
    void shouldReturn401WhenListUsersWithoutToken() throws Exception {

        mockMvc.perform(get("/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldReturn403WhenNormalUserListUsers() throws Exception {

        mockMvc.perform(get("/users")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("无权查看用户列表"));
    }

    @Test
    void shouldAllowAdminListUsersWithoutPassword() throws Exception {

        MvcResult result = mockMvc.perform(get("/users")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").exists())
                .andExpect(jsonPath("$[0].password").doesNotExist())
                .andReturn();

        String body = result.getResponse().getContentAsString();

        assertFalse(body.contains("password"), "响应不应包含 password 字段");
        assertFalse(body.contains("$2a$"), "响应不应包含密码摘要");
    }

    @Test
    void shouldReturn401WhenGetUserByIdWithoutToken() throws Exception {

        mockMvc.perform(get("/users/" + user.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldAllowNormalUserGetOwnProfileById() throws Exception {

        mockMvc.perform(get("/users/" + user.getId())
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().intValue()))
                .andExpect(jsonPath("$.username").value(USERNAME))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void shouldReturn403WhenNormalUserGetOtherProfile() throws Exception {

        mockMvc.perform(get("/users/" + other.getId())
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("无权查看其他用户信息"));
    }

    @Test
    void shouldAllowAdminGetUserById() throws Exception {

        mockMvc.perform(get("/users/" + other.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(other.getId().intValue()))
                .andExpect(jsonPath("$.username").value(OTHER_USERNAME))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void shouldReturn404WhenAdminGetMissingUser() throws Exception {

        mockMvc.perform(get("/users/99999999")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("用户不存在"));
    }

    // ==================== 测试辅助 ====================

    private User createUser(
            String username,
            String role,
            String status,
            String realName) {

        User newUser = new User();
        newUser.setUsername(username);
        newUser.setPassword(ENCODER.encode(PASSWORD));
        newUser.setRealName(realName);
        newUser.setPhone("13800000001");
        newUser.setEmail(username + "@test.com");
        newUser.setRole(role);
        newUser.setStatus(status);

        userMapper.insert(newUser);

        return newUser;
    }

    private void cleanTestUsers() {

        userMapper.delete(new QueryWrapper<User>()
                .in("username",
                        List.of(USERNAME, ADMIN_USERNAME, OTHER_USERNAME)));
    }
}
