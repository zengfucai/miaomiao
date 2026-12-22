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
        record(action, targetType, targetId, detail, ip, null, null);
    }

    public void record(String action, String targetType, Object targetId, String detail, String ip,
                       Object beforeValue, Object afterValue) {
        LoginUser operator = AuthContext.get();
        AuditLog log = new AuditLog();
        if (operator != null) {
            log.setOperatorId(operator.getUserId());
            log.setOperatorName(operator.getUsername());
        }
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId == null ? null : String.valueOf(targetId));
        log.setDetail(truncate(detail, 900));
        log.setBeforeValue(truncate(beforeValue == null ? null : String.valueOf(beforeValue), 900));
        log.setAfterValue(truncate(afterValue == null ? null : String.valueOf(afterValue), 900));
        log.setIp(ip);
        auditLogMapper.insert(log);
    }

    public List<java.util.Map<String, Object>> alerts() {
        return auditLogMapper.riskCounts(java.time.LocalDateTime.now().minusHours(24));
    }

    public String exportCsv(String action) {
        List<AuditLog> rows = auditLogMapper.search(action, null, 0, 5000);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("ID,操作人,动作,对象类型,对象ID,详情,变更前,变更后,IP,时间\r\n");
        for (AuditLog log : rows) {
            sb.append(csv(log.getId())).append(',')
                    .append(csv(log.getOperatorName())).append(',')
                    .append(csv(log.getAction())).append(',')
                    .append(csv(log.getTargetType())).append(',')
                    .append(csv(log.getTargetId())).append(',')
                    .append(csv(log.getDetail())).append(',')
                    .append(csv(log.getBeforeValue())).append(',')
                    .append(csv(log.getAfterValue())).append(',')
                    .append(csv(log.getIp())).append(',')
                    .append(csv(log.getCreatedAt() == null ? null : log.getCreatedAt().toString()))
                    .append("\r\n");
        }
        return sb.toString();
    }

    private String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() > max ? value.substring(0, max) + "..." : value;
    }

    private String csv(Object value) {
        if (value == null) return "";
        String text = String.valueOf(value).replace("\"", "\"\"");
        return "\"" + text + "\"";
    }

    public PageResult<AuditLog> search(String action, Long operatorId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<AuditLog> list = auditLogMapper.search(action, operatorId, (safePage - 1) * safeSize, safeSize);
        long total = auditLogMapper.countSearch(action, operatorId);
        return new PageResult<>(list, total, safePage, safeSize);
    }
}