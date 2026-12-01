
package com.campus.backend.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.User;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin/categories")
public class AdminCategoryController {

    private final CategoryMapper categoryMapper;
    private final ProductMapper productMapper;
    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;

    public AdminCategoryController(
            CategoryMapper categoryMapper,
            ProductMapper productMapper,
            UserMapper userMapper,
            JwtUtil jwtUtil) {
        this.categoryMapper = categoryMapper;
        this.productMapper = productMapper;
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 管理员身份校验：
     * 缺少/格式错误的凭证 -> 401
     * Token 无效或已过期 -> 401（由全局异常处理 JwtException）
     * 已登录但非管理员或账号非 ACTIVE -> 403
     */
    private void checkAdmin(String authorization) {

        if (authorization == null
                || !authorization.startsWith("Bearer ")) {
            throw new UnauthorizedException("请提供有效的登录凭证");
        }

        String token = authorization.substring(7).trim();

        if (token.isEmpty()) {
            throw new UnauthorizedException("请提供有效的登录凭证");
        }

        Long userId = jwtUtil.getUserId(token);

        if (userId == null) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        User user = userMapper.selectById(userId);

        if (user == null) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        if (!"ADMIN".equals(user.getRole())
                || !"ACTIVE".equals(user.getStatus())) {
            throw new ForbiddenException("无权访问分类管理");
        }
    }

    /**
     * 管理员查询全部分类（含启用与停用）
     * 按 sort_order 升序，sort_order 相同再按 id 升序
     */
    @GetMapping
    public Map<String, Object> listCategories(
            @RequestHeader("Authorization") String authorization) {

        checkAdmin(authorization);

        List<Category> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<Category>()
                        .orderByAsc(Category::getSortOrder)
                        .orderByAsc(Category::getId)
        );

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "查询分类成功");
        result.put("data", categories);

        return result;
    }

    /**
     * 管理员新增分类
     */
    @PostMapping
    public Map<String, Object> addCategory(
            @RequestHeader("Authorization") String authorization,
            @RequestBody Category category) {

        checkAdmin(authorization);

        if (category.getName() == null
                || category.getName().trim().isEmpty()
                || category.getName().trim().length() > 50) {
            throw new BusinessException("分类名称不能为空且不能超过50个字符");
        }

        category.setName(category.getName().trim());

        if (category.getSortOrder() == null) {
            category.setSortOrder(0);
        }

        category.setStatus(1);
        categoryMapper.insert(category);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "分类新增成功");
        result.put("data", category);

        return result;
    }

    /**
     * 管理员修改分类
     */
    @PutMapping("/{id}")
    public Map<String, Object> updateCategory(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id,
            @RequestBody Category request) {

        checkAdmin(authorization);

        Category category = categoryMapper.selectById(id);

        if (category == null) {
            throw new NotFoundException("分类不存在");
        }

        if (request.getName() == null
                || request.getName().trim().isEmpty()
                || request.getName().trim().length() > 50) {
            throw new BusinessException("分类名称不能为空且不能超过50个字符");
        }

        category.setName(request.getName().trim());

        if (request.getParentId() != null) {
            if (request.getParentId().equals(id)) {
                throw new BusinessException("父分类不能设置为自身");
            }
            category.setParentId(request.getParentId());
        }

        if (request.getSortOrder() != null) {
            category.setSortOrder(request.getSortOrder());
        }

        if (request.getStatus() != null) {
            category.setStatus(request.getStatus());
        }

        categoryMapper.updateById(category);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "分类修改成功");

        return result;
    }

    /**
     * 管理员停用分类
     */
    @PutMapping("/{id}/disable")
    public Map<String, Object> disableCategory(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id) {

        checkAdmin(authorization);

        Category category = categoryMapper.selectById(id);

        if (category == null) {
            throw new NotFoundException("分类不存在");
        }

        category.setStatus(0);
        categoryMapper.updateById(category);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "分类已停用");

        return result;
    }

    /**
     * 管理员启用分类
     */
    @PutMapping("/{id}/enable")
    public Map<String, Object> enableCategory(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id) {

        checkAdmin(authorization);

        Category category = categoryMapper.selectById(id);

        if (category == null) {
            throw new NotFoundException("分类不存在");
        }

        category.setStatus(1);
        categoryMapper.updateById(category);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "分类已启用");

        return result;
    }

    /**
     * 管理员删除分类
     *
     * <p>先校验子分类，再校验商品引用。商品引用统计包含已软删除商品：
     * 商品表 category_id 外键仍然存在，删除分类会破坏历史商品与订单追溯，
     * 因此只要存在任何关联商品就拒绝删除，由管理员先处理商品再删除分类。</p>
     */
    @DeleteMapping("/{id}")
    public Map<String, Object> deleteCategory(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id) {

        checkAdmin(authorization);

        Category category = categoryMapper.selectById(id);

        if (category == null) {
            throw new NotFoundException("分类不存在");
        }

        Long childCount = categoryMapper.selectCount(
                new LambdaQueryWrapper<Category>()
                        .eq(Category::getParentId, id)
        );

        if (childCount != null && childCount > 0) {
            throw new BusinessException("该分类下仍有子分类，不能删除");
        }

        // 统计全部分关联商品（含已软删除商品），避免外键约束报错或破坏历史数据
        Long productCount = productMapper.selectCount(
                new LambdaQueryWrapper<Product>()
                        .eq(Product::getCategoryId, id)
        );

        if (productCount != null && productCount > 0) {
            throw new BusinessException("该分类仍有关联商品，不能删除");
        }

        categoryMapper.deleteById(id);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "分类删除成功");

        return result;
    }
}
