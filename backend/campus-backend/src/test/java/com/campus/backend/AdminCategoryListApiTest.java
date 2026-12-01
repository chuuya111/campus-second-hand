package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理员分类列表接口只读集成测试。
 * 只执行 GET 请求与 SELECT 查询，不创建、不修改、不删除任何数据。
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminCategoryListApiTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CategoryMapper categoryMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();
    }

    @Test
    void adminShouldSeeAllCategories() throws Exception {

        User admin = findUser("ADMIN");
        assumeTrue(admin != null, "当前数据库没有可用的 ACTIVE 管理员账号");

        int expectedCount = categoryMapper.selectList(null).size();
        String token = jwtUtil.generateToken(admin.getId(), admin.getUsername());

        MvcResult result = mockMvc.perform(get("/admin/categories")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        List<Map<String, Object>> rows = JsonPath.read(body, "$.data");

        assertEquals(expectedCount, rows.size(),
                "管理员应看到全部（含停用）分类");

        for (Map<String, Object> row : rows) {
            assertNotNull(row.get("id"), "id 不能为空");
            assertNotNull(row.get("name"), "name 不能为空");
            assertNotNull(row.get("sortOrder"), "sortOrder 不能为空");
            assertNotNull(row.get("status"), "status 不能为空");
            assertNotNull(row.get("createdAt"), "createdAt 不能为空");
        }

        // 排序：sortOrder 升序，相同则 id 升序
        for (int i = 1; i < rows.size(); i++) {
            int prevSort = (Integer) rows.get(i - 1).get("sortOrder");
            int currSort = (Integer) rows.get(i).get("sortOrder");
            int prevId = (Integer) rows.get(i - 1).get("id");
            int currId = (Integer) rows.get(i).get("id");

            assertTrue(prevSort < currSort
                            || (prevSort == currSort && prevId < currId),
                    "分类应按 sortOrder、id 升序排列");
        }
    }

    @Test
    void shouldReturn401WithoutToken() throws Exception {

        mockMvc.perform(get("/admin/categories"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("请提供有效的登录凭证"));
    }

    @Test
    void shouldRejectNormalUser() throws Exception {

        User user = findUser("USER");
        assumeTrue(user != null, "当前数据库没有可用的 ACTIVE 普通用户");

        String token = jwtUtil.generateToken(user.getId(), user.getUsername());

        mockMvc.perform(get("/admin/categories")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("无权访问分类管理"));
    }

    @Test
    void publicCategoryEndpointShouldRemainUnchanged() throws Exception {

        int enabledCount = categoryMapper.selectList(
                new LambdaQueryWrapper<Category>()
                        .eq(Category::getStatus, 1)).size();

        MvcResult result = mockMvc.perform(get("/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        List<Map<String, Object>> rows = JsonPath.read(body, "$.data");

        assertEquals(enabledCount, rows.size(),
                "公开接口仍只返回启用分类");

        for (Map<String, Object> row : rows) {
            assertEquals(1, row.get("status"), "公开接口不应返回停用分类");
        }

        assertFalse(body.contains("password"), "响应不应包含敏感字段");
    }

    private User findUser(String role) {

        List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .eq(User::getRole, role)
                        .eq(User::getStatus, "ACTIVE")
                        .orderByAsc(User::getId)
                        .last("LIMIT 1"));

        return users.isEmpty() ? null : users.get(0);
    }
}
