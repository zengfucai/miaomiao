package com.miaomiao.address.service;

import com.miaomiao.address.entity.UserAddress;
import com.miaomiao.address.mapper.UserAddressMapper;
import com.miaomiao.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 收货地址服务：仅本人可见/可改，默认地址唯一，最多 20 条。
 */
@Service
@RequiredArgsConstructor
public class AddressService {

    private static final int MAX_ADDRESSES = 20;
    private static final Set<String> REGION_CODES = Set.of(
            "GUANGDONG", "GUANGXI", "ZHEJIANG", "JIANGSU", "SHANGHAI", "BEIJING", "OTHER");

    private final UserAddressMapper addressMapper;

    public List<UserAddress> list(Long userId) {
        return addressMapper.listByUser(userId);
    }

    public UserAddress requireOwned(Long userId, Long id) {
        if (id == null) {
            throw new BusinessException("请选择收货地址");
        }
        UserAddress addr = addressMapper.findOwned(id, userId);
        if (addr == null) {
            throw new BusinessException(404, "收货地址不存在");
        }
        return addr;
    }

    @Transactional
    public UserAddress create(Long userId, Map<String, Object> body) {
        long count = addressMapper.countByUser(userId);
        if (count >= MAX_ADDRESSES) {
            throw new BusinessException("最多保存 " + MAX_ADDRESSES + " 个收货地址，请先删除不用的地址");
        }
        UserAddress addr = parse(userId, body, new UserAddress());
        boolean makeDefault = count == 0 || Boolean.TRUE.equals(addr.getIsDefault());
        if (makeDefault) {
            addressMapper.clearDefault(userId);
        }
        addr.setIsDefault(makeDefault);
        addressMapper.insert(addr);
        return addressMapper.findById(addr.getId());
    }

    @Transactional
    public UserAddress update(Long userId, Long id, Map<String, Object> body) {
        UserAddress current = requireOwned(userId, id);
        UserAddress addr = parse(userId, body, current);
        boolean makeDefault = addr.getIsDefault() != null && addr.getIsDefault();
        if (makeDefault) {
            addressMapper.clearDefault(userId);
            addr.setIsDefault(true);
        } else if (Boolean.TRUE.equals(current.getIsDefault())) {
            // 已有默认地址不允许直接取消默认（需将其他地址设为默认）
            addr.setIsDefault(true);
        }
        addr.setId(id);
        addr.setUserId(userId);
        addressMapper.update(addr);
        return addressMapper.findById(id);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        UserAddress current = requireOwned(userId, id);
        addressMapper.delete(id, userId);
        if (Boolean.TRUE.equals(current.getIsDefault())) {
            List<UserAddress> rest = addressMapper.listByUser(userId);
            if (!rest.isEmpty()) {
                addressMapper.clearDefault(userId);
                addressMapper.markDefault(rest.get(0).getId(), userId);
            }
        }
    }

    @Transactional
    public UserAddress setDefault(Long userId, Long id) {
        requireOwned(userId, id);
        addressMapper.clearDefault(userId);
        addressMapper.markDefault(id, userId);
        return addressMapper.findById(id);
    }

    // ------------------------------------------------------------------

    private UserAddress parse(Long userId, Map<String, Object> body, UserAddress target) {
        if (body == null) {
            throw new BusinessException("地址信息不能为空");
        }
        String receiverName = str(body.get("receiverName"));
        String phone = str(body.get("phone"));
        String province = str(body.get("province"));
        String city = str(body.get("city"));
        String district = str(body.get("district"));
        String detail = str(body.get("detail"));

        if (receiverName.length() < 2 || receiverName.length() > 40) {
            throw new BusinessException("请填写 2~40 个字符的收货人姓名");
        }
        if (!phone.matches("^1[3-9]\\d{9}$")) {
            throw new BusinessException("请填写正确的 11 位手机号");
        }
        if (province.isEmpty() || city.isEmpty()) {
            throw new BusinessException("请选择省/市");
        }
        if (detail.length() < 5 || detail.length() > 200) {
            throw new BusinessException("详细地址需为 5~200 个字符");
        }
        String regionCode = str(body.get("provinceCode")).toUpperCase();
        if (!REGION_CODES.contains(regionCode)) {
            regionCode = codeOfProvince(province);
        }
        target.setUserId(userId);
        target.setReceiverName(receiverName);
        target.setPhone(phone);
        target.setProvinceCode(regionCode);
        target.setProvince(truncate(province, 40));
        target.setCity(truncate(city, 40));
        target.setDistrict(truncate(district, 40));
        target.setDetail(detail);
        Object def = body.get("isDefault");
        if (def != null) {
            target.setIsDefault(Boolean.parseBoolean(def.toString()));
        }
        return target;
    }

    private String codeOfProvince(String province) {
        String p = province == null ? "" : province.replace("省", "").replace("市", "").replace("壮族自治区", "")
                .replace("自治区", "");
        return switch (p) {
            case "广东" -> "GUANGDONG";
            case "广西" -> "GUANGXI";
            case "浙江" -> "ZHEJIANG";
            case "江苏" -> "JIANGSU";
            case "上海" -> "SHANGHAI";
            case "北京" -> "BEIJING";
            default -> "OTHER";
        };
    }

    private String str(Object v) {
        return v == null ? "" : v.toString().trim();
    }

    private String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}