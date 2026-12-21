package com.miaomiao.shipping.mapper;

import com.miaomiao.shipping.entity.FreightRule;
import com.miaomiao.shipping.entity.FreightTemplate;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface FreightMapper {

    @Select("SELECT * FROM freight_template WHERE shop_id = #{shopId} ORDER BY id DESC")
    List<FreightTemplate> findTemplatesByShop(Long shopId);

    @Select("SELECT * FROM freight_template WHERE id = #{id}")
    FreightTemplate findTemplateById(Long id);

    @Insert("""
            INSERT INTO freight_template(shop_id, name, charge_type, free_enabled, free_amount, status)
            VALUES(#{shopId}, #{name}, #{chargeType}, #{freeEnabled}, #{freeAmount}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertTemplate(FreightTemplate template);

    @Update("""
            UPDATE freight_template
            SET name = #{name}, charge_type = #{chargeType}, free_enabled = #{freeEnabled},
                free_amount = #{freeAmount}, status = #{status}
            WHERE id = #{id}
            """)
    int updateTemplate(FreightTemplate template);

    @Update("UPDATE freight_template SET status = #{status} WHERE id = #{id}")
    int updateTemplateStatus(@Param("id") Long id, @Param("status") String status);

    @Select("SELECT COUNT(*) FROM freight_template WHERE shop_id = #{shopId} AND name = #{name} AND id <> #{excludeId}")
    long countSameName(@Param("shopId") Long shopId, @Param("name") String name, @Param("excludeId") Long excludeId);

    @Select("SELECT * FROM freight_rule WHERE template_id = #{templateId} ORDER BY sort, id")
    List<FreightRule> findRules(Long templateId);

    @Delete("DELETE FROM freight_rule WHERE template_id = #{templateId}")
    int deleteRules(Long templateId);

    @Insert("""
            INSERT INTO freight_rule(template_id, region_codes, first_unit, first_price,
                                     additional_unit, additional_price, free_enabled, sort)
            VALUES(#{templateId}, #{regionCodes}, #{firstUnit}, #{firstPrice},
                   #{additionalUnit}, #{additionalPrice}, #{freeEnabled}, #{sort})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertRule(FreightRule rule);
}