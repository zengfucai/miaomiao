package com.miaomiao.catalog.mapper;

import com.miaomiao.catalog.entity.ProductBrand;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface BrandMapper {

    @Select("SELECT * FROM product_brand ORDER BY id DESC")
    List<ProductBrand> findAll();

    @Select("SELECT * FROM product_brand WHERE status = 'ACTIVE' ORDER BY id DESC")
    List<ProductBrand> findActive();

    @Select("SELECT * FROM product_brand WHERE id = #{id}")
    ProductBrand findById(Long id);

    @Insert("""
            INSERT INTO product_brand(name, logo_url, description, status)
            VALUES(#{name}, #{logoUrl}, #{description}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ProductBrand brand);

    @Update("""
            UPDATE product_brand SET name = #{name}, logo_url = #{logoUrl},
                description = #{description}, status = #{status}
            WHERE id = #{id}
            """)
    int update(ProductBrand brand);

    @Select("SELECT COUNT(*) FROM product_brand WHERE name = #{name} AND id <> #{excludeId}")
    long countSameName(@Param("name") String name, @Param("excludeId") Long excludeId);
}