package com.miaomiao.cardkey.mapper;

import com.miaomiao.cardkey.entity.CardKey;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface CardKeyMapper {

    @Insert("""
            INSERT IGNORE INTO card_key(spu_id, sku_id, card_hash, card_content, status, created_by)
            VALUES(#{spuId}, #{skuId}, #{cardHash}, #{cardContent}, #{status}, #{createdBy})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertIgnore(CardKey cardKey);

    @Select("SELECT * FROM card_key WHERE id = #{id}")
    CardKey findById(Long id);

    @Select("SELECT COUNT(*) FROM card_key WHERE sku_id = #{skuId} AND status = #{status}")
    long countBySkuAndStatus(@Param("skuId") Long skuId, @Param("status") String status);

    @Select("SELECT COUNT(*) FROM card_key WHERE spu_id = #{spuId} AND status = #{status}")
    long countBySpuAndStatus(@Param("spuId") Long spuId, @Param("status") String status);

    @Select("""
            <script>
            SELECT COUNT(*) FROM card_key WHERE spu_id = #{spuId} AND sku_id = #{skuId}
            <if test="status != null and status != ''"> AND status = #{status}</if>
            </script>
            """)
    long countBySpuSku(@Param("spuId") Long spuId, @Param("skuId") Long skuId, @Param("status") String status);

    @Select("""
            <script>
            SELECT * FROM card_key WHERE spu_id = #{spuId} AND sku_id = #{skuId}
            <if test="status != null and status != ''"> AND status = #{status}</if>
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<CardKey> list(@Param("spuId") Long spuId, @Param("skuId") Long skuId, @Param("status") String status,
                       @Param("offset") int offset, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM card_key WHERE spu_id = #{spuId} AND sku_id = #{skuId} AND card_hash = #{hash}")
    long countByHash(@Param("spuId") Long spuId, @Param("skuId") Long skuId, @Param("hash") String hash);

    /** 锁定一条可用卡密（当前读，避免并发拿到同一条） */
    @Select("SELECT id FROM card_key WHERE sku_id = #{skuId} AND status = 'AVAILABLE' ORDER BY id LIMIT 1 FOR UPDATE")
    Long lockOneAvailableId(Long skuId);

    @Update("UPDATE card_key SET status = 'USED', ref_type = #{refType}, ref_id = #{refId}, used_at = NOW() " +
            "WHERE id = #{id} AND status = 'AVAILABLE'")
    int casMarkUsed(@Param("id") Long id, @Param("refType") String refType, @Param("refId") Long refId);

    @Update("UPDATE card_key SET status = 'VOID' WHERE id = #{id} AND status = 'AVAILABLE'")
    int casMarkVoid(Long id);

    @Select("SELECT * FROM card_key WHERE sku_id = #{skuId} AND ref_type = #{refType} AND ref_id = #{refId} ORDER BY id")
    List<CardKey> findByRef(@Param("skuId") Long skuId, @Param("refType") String refType, @Param("refId") Long refId);
}