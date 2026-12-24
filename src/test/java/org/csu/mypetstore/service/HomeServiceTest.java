package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.csu.mypetstore.dto.CategoryNavigation;
import org.csu.mypetstore.entity.Category;
import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.mapper.CategoryMapper;
import org.csu.mypetstore.mapper.ProductMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HomeServiceTest {

    @Mock
    private CategoryMapper categoryMapper;

    @Mock
    private ProductMapper productMapper;

    private HomeService homeService;

    @BeforeAll
    static void initializeEntityMetadata() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "HomeServiceTestCategory"),
                Category.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "HomeServiceTestProduct"),
                Product.class);
    }

    @BeforeEach
    void setUp() {
        homeService = new HomeService(categoryMapper, productMapper);
    }

    @Test
    void groupsSecondaryCategoriesUnderTheirParentsInQueryOrder() {
        // 模拟数据库按 sort_order、id 排好的结果；根节点和子节点可以交错。
        when(categoryMapper.selectList(any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<Category> query = invocation.getArgument(0);
            assertEquals("ORDER BY sort_order ASC,id ASC", query.getSqlSegment().strip());
            return List.of(
                    category(1L, null, "DOGS", "犬类"),
                    category(101L, 1L, "DOGS_PETS", "宠物"),
                    category(201L, 2L, "CATS_PETS", "宠物"),
                    category(2L, null, "CATS", "猫类"),
                    category(102L, 1L, "DOGS_SUPPLIES", "用品"),
                    category(3L, null, "FISH", "水族"));
        });

        List<CategoryNavigation> result = homeService.findCategoryNavigation();

        assertEquals(List.of(
                new CategoryNavigation(1L, "DOGS", "犬类", List.of(
                        new CategoryNavigation(101L, "DOGS_PETS", "宠物", List.of()),
                        new CategoryNavigation(102L, "DOGS_SUPPLIES", "用品", List.of()))),
                new CategoryNavigation(2L, "CATS", "猫类", List.of(
                        new CategoryNavigation(201L, "CATS_PETS", "宠物", List.of()))),
                new CategoryNavigation(3L, "FISH", "水族", List.of())), result);
        verify(categoryMapper).selectList(any());
        verifyNoInteractions(productMapper);
    }

    @Test
    void returnsEmptyNavigationWhenThereAreNoCategories() {
        when(categoryMapper.selectList(any())).thenReturn(List.of());

        assertTrue(homeService.findCategoryNavigation().isEmpty());
    }

    @Test
    void requestsOnlyOnSaleNewArrivalsWithStableDescendingOrderAndLimitThree() {
        Product product = new Product();
        when(productMapper.selectList(any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<Product> query = invocation.getArgument(0);
            assertProductQuery(query, "created_at DESC,id DESC", 3);
            return List.of(product);
        });

        // 商品不足三项时直接返回实际结果，不补齐。
        assertEquals(List.of(product), homeService.findNewArrivals());
        verifyNoInteractions(categoryMapper);
    }

    @Test
    void requestsOnlyOnSaleFeaturedProductsWithStableAscendingOrderAndLimitFour() {
        Product product = new Product();
        when(productMapper.selectList(any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<Product> query = invocation.getArgument(0);
            assertProductQuery(query, "sort_order ASC,id ASC", 4);
            return List.of(product);
        });

        assertEquals(List.of(product), homeService.findFeaturedProducts());
    }

    @Test
    void allowsTheSameProductInBothSections() {
        Product sharedProduct = new Product();
        when(productMapper.selectList(any())).thenReturn(List.of(sharedProduct));

        assertSame(sharedProduct, homeService.findNewArrivals().getFirst());
        assertSame(sharedProduct, homeService.findFeaturedProducts().getFirst());
    }

    @Test
    void returnsEmptyProductSectionsWithoutInventingProducts() {
        when(productMapper.selectList(any())).thenReturn(List.of());

        assertTrue(homeService.findNewArrivals().isEmpty());
        assertTrue(homeService.findFeaturedProducts().isEmpty());
    }

    @Test
    void propagatesCategoryQueryFailuresInsteadOfReturningEmptyNavigation() {
        DataAccessResourceFailureException expected =
                new DataAccessResourceFailureException("Category query failed");
        when(categoryMapper.selectList(any())).thenThrow(expected);

        assertSame(expected, assertThrows(DataAccessResourceFailureException.class,
                () -> homeService.findCategoryNavigation()));
    }

    @Test
    void propagatesNewArrivalQueryFailuresInsteadOfReturningAnEmptySection() {
        DataAccessResourceFailureException expected =
                new DataAccessResourceFailureException("New arrival query failed");
        when(productMapper.selectList(any())).thenThrow(expected);

        assertSame(expected, assertThrows(DataAccessResourceFailureException.class,
                () -> homeService.findNewArrivals()));
    }

    @Test
    void propagatesFeaturedQueryFailuresInsteadOfReturningAnEmptySection() {
        DataAccessResourceFailureException expected =
                new DataAccessResourceFailureException("Featured query failed");
        when(productMapper.selectList(any())).thenThrow(expected);

        assertSame(expected, assertThrows(DataAccessResourceFailureException.class,
                () -> homeService.findFeaturedProducts()));
    }

    private static Category category(Long id, Long parentId, String code, String name) {
        Category category = new Category();
        category.setId(id);
        category.setParentId(parentId);
        category.setCode(code);
        category.setName(name);
        return category;
    }

    private static void assertProductQuery(LambdaQueryWrapper<Product> query, String orderBy, int limit) {
        String sql = query.getSqlSegment();
        assertTrue(sql.startsWith("(status = #{"), sql);
        assertTrue(sql.endsWith("ORDER BY " + orderBy + " LIMIT " + limit), sql);
        assertEquals(List.of("ON_SALE"), List.copyOf(query.getParamNameValuePairs().values()));
        // 零库存仍可展示，不额外添加库存过滤、销量统计或跨栏去重条件。
        assertTrue(!sql.contains("stock"), sql);
    }
}
