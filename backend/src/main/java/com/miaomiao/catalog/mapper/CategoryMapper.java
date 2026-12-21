package com.miaomiao.catalog.mapper;

import com.miaomiao.catalog.entity.ProductCategory;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface CategoryMapper {

    @Select("SELECT * FROM product_category ORDER BY level, sort, id")
    List<ProductCategory> findAll();

    @Select("SELECT * FROM product_category WHERE id = #{id}")
    ProductCategory findById(Long id);

    @Insert("""
            INSERT INTO product_category(parent_id, name, level, sort, icon, commission_rate, status)
            VALUES(#{parentId}, #{name}, #{level}, #{sort}, #{icon}, #{commissionRate}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ProductCategory category);

    @Update("""
            UPDATE product_category
            SET name = #{name}, sort = #{sort}, icon = #{icon},
                commission_rate = #{commissionRate}, status = #{status}
            WHERE id = #{id}
            """)
    int update(ProductCategory category);

    @Select("SELECT COUNT(*) FROM product_category WHERE parent_id = #{parentId}")
    long countChildren(Long parentId);

    @Select("""
            SELECT COUNT(*) FROM product_category
            WHERE parent_id = #{parentId} AND name = #{name} AND id <> #{excludeId}
            """)
    long countSameName(@Param("parentId") Long parentId,
                       @Param("name") String name,
                       @Param("excludeId") Long excludeId);
}