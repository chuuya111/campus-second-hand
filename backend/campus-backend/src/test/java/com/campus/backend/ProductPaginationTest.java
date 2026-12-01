package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.Product;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.ProductMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商品列表分页查询测试
 * 使用临时测试商品，测试前后自动清理，不修改真实业务数据
 */
@SpringBootTest
@ActiveProfiles("test")
class ProductPaginationTest {

    private static final String PREFIX = "S44T_";

    private static final String PAGE_KEYWORD = "S44T_PAGE";
    private static final String OTHER_KEYWORD = "S44T_OTHER";
    private static final String CONDITION_NEW = "S44T_NEW";
    private static final String CONDITION_OLD = "S44T_OLD";

    private static final LocalDateTime BASE_TIME =
            LocalDateTime.of(2026, 1, 1, 10, 0);

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private MerchantMapper merchantMapper;

    @Autowired
    private CategoryMapper categoryMapper;

    private MockMvc mockMvc;

    private Long categoryA;
    private Long categoryB;

    /**
     * 下标 i 对应 createdAt = BASE_TIME + i 分钟
     */
    private final List<Long> saleIds = new ArrayList<>();

    @BeforeEach
    void setUp() {

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanTestProducts();

        Merchant merchant = merchantMapper.selectList(null)
                .stream()
                .findFirst()
                .orElse(null);

        assertNotNull(merchant, "数据库中必须存在商家，才能插入测试商品");

        List<Category> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<Category>()
                        .orderByAsc(Category::getId));

        assertTrue(categories.size() >= 2, "数据库中至少需要两个分类");

        categoryA = categories.get(0).getId();
        categoryB = categories.get(1).getId();

        saleIds.clear();

        for (int i = 0; i < 12; i++) {

            Product product = insertProduct(
                    "S44T_PAGE_" + String.format("%02d", i),
                    merchant.getId(),
                    categoryA,
                    CONDITION_NEW,
                    new BigDecimal(100 + i),
                    "ON_SALE",
                    BASE_TIME.plusMinutes(i)
            );

            saleIds.add(product.getId());
        }

        // 其他关键词、其他分类、其他成色的在售商品
        insertProduct("S44T_OTHER_0", merchant.getId(), categoryB,
                CONDITION_OLD, new BigDecimal("50"), "ON_SALE", BASE_TIME);
        insertProduct("S44T_OTHER_1", merchant.getId(), categoryB,
                CONDITION_OLD, new BigDecimal("60"), "ON_SALE", BASE_TIME);

        // 非公开状态商品，不应出现在列表
        insertProduct("S44T_PAGE_HIDDEN_PENDING", merchant.getId(), categoryA,
                CONDITION_NEW, new BigDecimal("70"), "PENDING", BASE_TIME);
        insertProduct("S44T_PAGE_HIDDEN_OFFSALE", merchant.getId(), categoryA,
                CONDITION_NEW, new BigDecimal("80"), "OFF_SALE", BASE_TIME);
    }

    @AfterEach
    void tearDown() {
        cleanTestProducts();
    }

    // ==================== 分页基础 ====================

    @Test
    void shouldUseDefaultPageAndSize() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.total").value(12))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(10));
    }

    @Test
    void shouldReturnSpecifiedPageAndSize() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("page", "2")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.size").value(5))
                .andExpect(jsonPath("$.data.total").value(12))
                .andExpect(jsonPath("$.data.totalPages").value(3))
                .andExpect(jsonPath("$.data.records.length()").value(5));
    }

    @Test
    void shouldReturnCorrectFirstPage() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                // 默认按发布时间倒序，最新的是 i=11，最旧的在第 2 页
                .andExpect(jsonPath("$.data.records[0].product.id")
                        .value(saleIds.get(11).intValue()))
                .andExpect(jsonPath("$.data.records[9].product.id")
                        .value(saleIds.get(2).intValue()));
    }

    @Test
    void shouldReturnCorrectSecondPageWithoutOverlap() throws Exception {

        MvcResult firstPage = mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andReturn();

        MvcResult secondPage = mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("page", "2")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andReturn();

        List<Number> firstIds = JsonPath.read(
                firstPage.getResponse().getContentAsString(),
                "$.data.records[*].product.id");

        List<Number> secondIds = JsonPath.read(
                secondPage.getResponse().getContentAsString(),
                "$.data.records[*].product.id");

        assertEquals(10, firstIds.size());
        assertEquals(2, secondIds.size());

        for (Number id : secondIds) {
            assertTrue(firstIds.stream()
                            .noneMatch(first -> first.longValue()
                                    == id.longValue()),
                    "第二页记录不能与第一页重复");
        }
    }

    @Test
    void shouldCalculateTotalFromFilteredData() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", OTHER_KEYWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.records.length()").value(2));
    }

    // ==================== 筛选条件 + 分页 ====================

    @Test
    void shouldFilterByCategoryWithPagination() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("categoryId", String.valueOf(categoryA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(12));

        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("categoryId", String.valueOf(categoryB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.records.length()").value(0));
    }

    @Test
    void shouldFilterByKeywordWithPagination() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", OTHER_KEYWORD)
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(1));

        mockMvc.perform(get("/products")
                        .param("keyword", OTHER_KEYWORD)
                        .param("page", "2")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records.length()").value(1));
    }

    @Test
    void shouldFilterByConditionLevelWithPagination() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("conditionLevel", CONDITION_NEW))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(12));

        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("conditionLevel", CONDITION_OLD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void shouldKeepSortRulesWithPagination() throws Exception {

        MvcResult ascResult = mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("sort", "price_asc")
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andReturn();

        List<Number> ascPrices = JsonPath.read(
                ascResult.getResponse().getContentAsString(),
                "$.data.records[*].product.price");

        assertEquals(5, ascPrices.size());
        assertEquals(100.0, ascPrices.get(0).doubleValue(), 0.001);
        assertEquals(104.0, ascPrices.get(4).doubleValue(), 0.001);

        MvcResult descResult = mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("sort", "price_desc")
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andReturn();

        List<Number> descPrices = JsonPath.read(
                descResult.getResponse().getContentAsString(),
                "$.data.records[*].product.price");

        assertEquals(111.0, descPrices.get(0).doubleValue(), 0.001);
        assertEquals(107.0, descPrices.get(4).doubleValue(), 0.001);
    }

    // ==================== 参数校验 ====================

    @Test
    void shouldRejectPageLessThanOne() throws Exception {

        mockMvc.perform(get("/products")
                        .param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("页码必须大于等于1"));
    }

    @Test
    void shouldRejectSizeLessThanOne() throws Exception {

        mockMvc.perform(get("/products")
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("每页数量必须大于等于1"));
    }

    @Test
    void shouldRejectSizeGreaterThanHundred() throws Exception {

        mockMvc.perform(get("/products")
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("每页数量不能超过100"));
    }

    @Test
    void shouldRejectNonNumericPage() throws Exception {

        mockMvc.perform(get("/products")
                        .param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(
                        org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false));
    }

    // ==================== 边界情况 ====================

    @Test
    void shouldReturnEmptyResultWhenNoData() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", "S44T_NONE_EXIST"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.totalPages").value(0))
                .andExpect(jsonPath("$.data.records.length()").value(0));
    }

    @Test
    void shouldReturnEmptyRecordsWhenPageBeyondTotal() throws Exception {

        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("page", "99")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(99))
                .andExpect(jsonPath("$.data.total").value(12))
                .andExpect(jsonPath("$.data.records.length()").value(0));
    }

    @Test
    void shouldNotOverflowOffsetWhenPageIsExtremelyLarge() throws Exception {

        // page 取 int 最大值，size 取上限，若 offset 用 int 计算会溢出为负数
        mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("page", String.valueOf(Integer.MAX_VALUE))
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page")
                        .value(Integer.MAX_VALUE))
                .andExpect(jsonPath("$.data.size").value(100))
                .andExpect(jsonPath("$.data.total").value(12))
                .andExpect(jsonPath("$.data.records.length()").value(0));
    }

    @Test
    void shouldOnlyReturnOnSaleProducts() throws Exception {

        // 两个隐藏商品名称均含 S44T_PAGE_HIDDEN，但状态非 ON_SALE
        mockMvc.perform(get("/products")
                        .param("keyword", "S44T_PAGE_HIDDEN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.records.length()").value(0));

        // 正常列表中也不能出现隐藏商品
        MvcResult result = mockMvc.perform(get("/products")
                        .param("keyword", PAGE_KEYWORD)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn();

        List<Number> ids = JsonPath.read(
                result.getResponse().getContentAsString(),
                "$.data.records[*].product.id");

        assertEquals(12, ids.size());

        for (Number id : ids) {
            assertTrue(saleIds.contains(id.longValue()),
                    "列表只能包含 ON_SALE 测试商品");
        }
    }

    // ==================== 测试辅助 ====================

    private Product insertProduct(
            String name,
            Long merchantId,
            Long categoryId,
            String conditionLevel,
            BigDecimal price,
            String status,
            LocalDateTime createdAt) {

        Product product = new Product();
        product.setMerchantId(merchantId);
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S4-4 分页测试商品");
        product.setPrice(price);
        product.setStock(10);
        product.setSales(0);
        product.setConditionLevel(conditionLevel);
        product.setNegotiable(0);
        product.setStatus(status);
        product.setCreatedAt(createdAt);

        productMapper.insert(product);

        return product;
    }

    private void cleanTestProducts() {

        productMapper.delete(new LambdaQueryWrapper<Product>()
                .likeRight(Product::getName, PREFIX));
    }
}
