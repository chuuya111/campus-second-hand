package com.campus.backend;

import com.campus.backend.controller.AdminCategoryController;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.User;
import com.campus.backend.exception.GlobalExceptionHandler;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理员分类管理接口测试
 * 使用 standalone MockMvc + Mock Mapper/JwtUtil，不连接数据库、不产生任何写入。
 */
class AdminCategoryControllerTest {

    private static final long ADMIN_ID = 101L;
    private static final long USER_ID = 102L;

    private CategoryMapper categoryMapper;
    private ProductMapper productMapper;
    private UserMapper userMapper;
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {

        categoryMapper = mock(CategoryMapper.class);
        productMapper = mock(ProductMapper.class);
        userMapper = mock(UserMapper.class);
        jwtUtil = mock(JwtUtil.class);

        when(jwtUtil.getUserId("admin-token")).thenReturn(ADMIN_ID);
        when(jwtUtil.getUserId("user-token")).thenReturn(USER_ID);
        when(jwtUtil.getUserId("bad-token"))
                .thenThrow(new JwtException("JWT invalid"));

        when(userMapper.selectById(ADMIN_ID))
                .thenReturn(user(ADMIN_ID, "ADMIN", "ACTIVE"));
        when(userMapper.selectById(USER_ID))
                .thenReturn(user(USER_ID, "USER", "ACTIVE"));

        mockMvc = MockMvcBuilders
                .standaloneSetup(new AdminCategoryController(
                        categoryMapper, productMapper, userMapper, jwtUtil))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // ==================== GET /admin/categories ====================

    @Test
    void shouldReturnAllCategoriesIncludingDisabledForAdmin() throws Exception {

        when(categoryMapper.selectList(any())).thenReturn(List.of(
                category(1L, "数码产品", 1, 1),
                category(2L, "书籍教材", 2, 0)
        ));

        mockMvc.perform(get("/admin/categories")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(1))
                .andExpect(jsonPath("$.data[0].name").value("数码产品"))
                .andExpect(jsonPath("$.data[0].sortOrder").value(1))
                .andExpect(jsonPath("$.data[0].status").value(1))
                .andExpect(jsonPath("$.data[0].createdAt").exists())
                .andExpect(jsonPath("$.data[1].status").value(0));
    }

    @Test
    void shouldReturn401WhenAuthorizationHeaderMissing() throws Exception {

        mockMvc.perform(get("/admin/categories"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("请提供有效的登录凭证"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn401WhenBearerFormatWrong() throws Exception {

        mockMvc.perform(get("/admin/categories")
                        .header("Authorization", "Token admin-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message")
                        .value("请提供有效的登录凭证"));
    }

    @Test
    void shouldReturn401WhenBearerTokenBlank() throws Exception {

        mockMvc.perform(get("/admin/categories")
                        .header("Authorization", "Bearer    "))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message")
                        .value("请提供有效的登录凭证"));
    }

    @Test
    void shouldReturn401WhenTokenInvalid() throws Exception {

        mockMvc.perform(get("/admin/categories")
                        .header("Authorization", "Bearer bad-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message")
                        .value("登录凭证无效或已过期"));
    }

    @Test
    void shouldReturn403WhenNormalUserAccessAdminCategories() throws Exception {

        mockMvc.perform(get("/admin/categories")
                        .header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("无权访问分类管理"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn403WhenAdminAccountInactive() throws Exception {

        when(userMapper.selectById(ADMIN_ID))
                .thenReturn(user(ADMIN_ID, "ADMIN", "REJECTED"));

        mockMvc.perform(get("/admin/categories")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("无权访问分类管理"));
    }

    // ==================== 分类不存在 -> 404 ====================

    @Test
    void shouldReturn404WhenUpdateMissingCategory() throws Exception {

        when(categoryMapper.selectById(999L)).thenReturn(null);

        mockMvc.perform(put("/admin/categories/999")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"新名称\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("分类不存在"));
    }

    @Test
    void shouldReturn404WhenDisableMissingCategory() throws Exception {

        when(categoryMapper.selectById(999L)).thenReturn(null);

        mockMvc.perform(put("/admin/categories/999/disable")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("分类不存在"));
    }

    @Test
    void shouldReturn404WhenEnableMissingCategory() throws Exception {

        when(categoryMapper.selectById(999L)).thenReturn(null);

        mockMvc.perform(put("/admin/categories/999/enable")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("分类不存在"));
    }

    @Test
    void shouldReturn404WhenDeleteMissingCategory() throws Exception {

        when(categoryMapper.selectById(999L)).thenReturn(null);

        mockMvc.perform(delete("/admin/categories/999")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("分类不存在"));
    }

    // ==================== 业务校验 -> 400 ====================

    @Test
    void shouldReturn400WhenCreateNameBlank() throws Exception {

        mockMvc.perform(post("/admin/categories")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("分类名称不能为空且不能超过50个字符"));
    }

    @Test
    void shouldReturn400WhenCreateNameTooLong() throws Exception {

        String name = "分".repeat(51);

        mockMvc.perform(post("/admin/categories")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("分类名称不能为空且不能超过50个字符"));
    }

    @Test
    void shouldReturn400WhenUpdateNameBlank() throws Exception {

        when(categoryMapper.selectById(1L))
                .thenReturn(category(1L, "数码产品", 1, 1));

        mockMvc.perform(put("/admin/categories/1")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("分类名称不能为空且不能超过50个字符"));
    }

    @Test
    void shouldReturn400WhenParentEqualsSelf() throws Exception {

        when(categoryMapper.selectById(1L))
                .thenReturn(category(1L, "数码产品", 1, 1));

        mockMvc.perform(put("/admin/categories/1")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"数码产品\",\"parentId\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("父分类不能设置为自身"));
    }

    // ==================== 删除保护 -> 400 ====================

    @Test
    void shouldReturn400WhenDeleteCategoryWithChildren() throws Exception {

        when(categoryMapper.selectById(1L))
                .thenReturn(category(1L, "数码产品", 1, 1));
        // 第一次 selectCount 为子分类检查，返回 1
        when(categoryMapper.selectCount(any())).thenReturn(1L);

        mockMvc.perform(delete("/admin/categories/1")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("该分类下仍有子分类，不能删除"));
    }

    @Test
    void shouldReturn400WhenDeleteCategoryReferencedByProducts()
            throws Exception {

        when(categoryMapper.selectById(1L))
                .thenReturn(category(1L, "数码产品", 1, 1));
        // 先子分类 0，再商品引用 2
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(productMapper.selectCount(any())).thenReturn(2L);

        mockMvc.perform(delete("/admin/categories/1")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("该分类仍有关联商品，不能删除"));
    }

    @Test
    void shouldAllowDeletingDisabledCategoryWithoutProducts() throws Exception {

        when(categoryMapper.selectById(10L))
                .thenReturn(category(10L, "已停用分类", 10, 0));
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(productMapper.selectCount(any())).thenReturn(0L);
        when(categoryMapper.deleteById(anyLong())).thenReturn(1);

        mockMvc.perform(delete("/admin/categories/10")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("分类删除成功"));
    }

    @Test
    void shouldReturn200WhenDeleteCategoryUnreferenced() throws Exception {

        when(categoryMapper.selectById(9L))
                .thenReturn(category(9L, "临时分类", 9, 1));
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(productMapper.selectCount(any())).thenReturn(0L);
        when(categoryMapper.deleteById(anyLong())).thenReturn(1);

        mockMvc.perform(delete("/admin/categories/9")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("分类删除成功"));
    }

    // ==================== 测试辅助 ====================

    private User user(long id, String role, String status) {

        User user = new User();
        user.setId(id);
        user.setUsername("test_" + id);
        user.setRole(role);
        user.setStatus(status);

        return user;
    }

    private Category category(long id, String name, int sortOrder, int status) {

        Category category = new Category();
        category.setId(id);
        category.setName(name);
        category.setSortOrder(sortOrder);
        category.setStatus(status);
        category.setCreatedAt(LocalDateTime.of(2026, 11, 15, 16, 37, 2));

        return category;
    }
}
