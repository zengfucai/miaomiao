package com.miaomiao.audit.service;

import com.miaomiao.audit.entity.AuditLog;
import com.miaomiao.audit.mapper.AuditLogMapper;
import com.miaomiao.common.PageResult;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogMapper auditLogMapper;

    public void record(String action, String targetType, Object targetId, String detail, String ip) {
        LoginUser operator = AuthContext.get();
        AuditLog log = new AuditLog();
        if (operator != null) {
            log.setOperatorId(operator.getUserId());
            log.setOperatorName(operator.getUsername());
        }
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId == null ? null : String.valueOf(targetId));
        if (detail != null && detail.length() > 900) {
            detail = detail.substring(0, 900) + "...";
        }
        log.setDetail(detail);
        log.setIp(ip);
        auditLogMapper.insert(log);
    }

    public PageResult<AuditLog> search(String action, Long operatorId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<AuditLog> list = auditLogMapper.search(action, operatorId, (safePage - 1) * safeSize, safeSize);
        long total = auditLogMapper.countSearch(action, operatorId);
        return new PageResult<>(list, total, safePage, safeSize);
    }
}