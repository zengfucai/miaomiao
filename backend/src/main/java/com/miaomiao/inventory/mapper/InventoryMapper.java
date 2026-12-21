package com.miaomiao.inventory.mapper;

import com.miaomiao.inventory.entity.InventoryFlow;
import com.miaomiao.inventory.entity.InventoryReservation;
import com.miaomiao.inventory.entity.SkuInventory;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface InventoryMapper {

    @Select("SELECT * FROM sku_inventory WHERE sku_id = #{skuId}")
    SkuInventory findBySkuId(Long skuId);

    @Select("SELECT * FROM sku_inventory WHERE sku_id = #{skuId} FOR UPDATE")
    SkuInventory findBySkuIdForUpdate(Long skuId);

    @Insert("INSERT INTO sku_inventory(sku_id, available, reserved, sold, frozen) VALUES(#{skuId}, #{available}, 0, 0, 0)")
    int insertInventory(SkuInventory inventory);

    // ---------------- 条件更新（防超卖核心） ----------------

    @Update("UPDATE sku_inventory SET available = available + #{qty}, frozen = frozen - #{qty} " +
            "WHERE sku_id = #{skuId} AND frozen >= #{qty}")
    int unfreezeToAvailable(@Param("skuId") Long skuId, @Param("qty") int qty);

    @Update("UPDATE sku_inventory SET available = available + #{qty} " +
            "WHERE sku_id = #{skuId}")
    int addAvailable(@Param("skuId") Long skuId, @Param("qty") int qty);

    @Update("UPDATE sku_inventory SET available = available - #{qty} " +
            "WHERE sku_id = #{skuId} AND available >= #{qty}")
    int deductAvailable(@Param("skuId") Long skuId, @Param("qty") int qty);

    @Update("UPDATE sku_inventory SET available = available - #{qty}, reserved = reserved + #{qty} " +
            "WHERE sku_id = #{skuId} AND available >= #{qty}")
    int reserve(@Param("skuId") Long skuId, @Param("qty") int qty);

    @Update("UPDATE sku_inventory SET reserved = reserved - #{qty}, sold = sold + #{qty} " +
            "WHERE sku_id = #{skuId} AND reserved >= #{qty}")
    int confirm(@Param("skuId") Long skuId, @Param("qty") int qty);

    @Update("UPDATE sku_inventory SET available = available + #{qty}, reserved = reserved - #{qty} " +
            "WHERE sku_id = #{skuId} AND reserved >= #{qty}")
    int release(@Param("skuId") Long skuId, @Param("qty") int qty);

    @Update("UPDATE sku_inventory SET sold = sold - #{qty}, available = available + #{qty} " +
            "WHERE sku_id = #{skuId} AND sold >= #{qty}")
    int restoreSold(@Param("skuId") Long skuId, @Param("qty") int qty);

    // ---------------- 流水 ----------------

    @Insert("""
            INSERT INTO inventory_flow(sku_id, type, delta_available, delta_reserved, delta_sold, delta_frozen,
                                       after_available, after_reserved, after_sold, after_frozen,
                                       ref_type, ref_id, remark, operator_id)
            VALUES(#{skuId}, #{type}, #{deltaAvailable}, #{deltaReserved}, #{deltaSold}, #{deltaFrozen},
                   #{afterAvailable}, #{afterReserved}, #{afterSold}, #{afterFrozen},
                   #{refType}, #{refId}, #{remark}, #{operatorId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertFlow(InventoryFlow flow);

    @Select("""
            <script>
            SELECT * FROM inventory_flow WHERE sku_id = #{skuId}
            <if test="type != null and type != ''"> AND type = #{type}</if>
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<InventoryFlow> findFlows(@Param("skuId") Long skuId, @Param("type") String type,
                                  @Param("offset") int offset, @Param("limit") int limit);

    // ---------------- 预占单 ----------------

    @Select("SELECT * FROM inventory_reservation WHERE sku_id = #{skuId} AND ref_type = #{refType} AND ref_id = #{refId}")
    InventoryReservation findReservation(@Param("skuId") Long skuId,
                                         @Param("refType") String refType,
                                         @Param("refId") Long refId);

    @Select("SELECT * FROM inventory_reservation WHERE id = #{id}")
    InventoryReservation findReservationById(Long id);

    @Select("SELECT * FROM inventory_reservation WHERE ref_type = #{refType} AND ref_id = #{refId}")
    List<InventoryReservation> findReservationsByRef(@Param("refType") String refType, @Param("refId") Long refId);

    @Insert("""
            INSERT INTO inventory_reservation(sku_id, quantity, ref_type, ref_id, status, expire_at)
            VALUES(#{skuId}, #{quantity}, #{refType}, #{refId}, #{status}, #{expireAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertReservation(InventoryReservation reservation);

    @Update("UPDATE inventory_reservation SET status = #{to} WHERE id = #{id} AND status = #{from}")
    int casReservationStatus(@Param("id") Long id, @Param("from") String from, @Param("to") String to);

    /** 线下转账审核期间延长预占有效期，避免库存预占先于订单审核过期 */
    @Update("UPDATE inventory_reservation SET expire_at = #{expireAt} " +
            "WHERE ref_type = #{refType} AND ref_id = #{refId} AND status = 'RESERVED'")
    int updateReservationExpire(@Param("refType") String refType, @Param("refId") Long refId,
                                @Param("expireAt") java.time.LocalDateTime expireAt);

    /** 查询所有已过期但仍预占的库存（用于定时释放） */
    @Select("SELECT * FROM inventory_reservation WHERE status = 'RESERVED' AND expire_at IS NOT NULL AND expire_at < NOW() LIMIT 100")
    List<InventoryReservation> findExpiredReservations();
}