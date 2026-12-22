package com.mocklens.service;

import com.mocklens.common.ApiException;
import com.mocklens.domain.AuditEntity;
import com.mocklens.domain.UserEntity;
import com.mocklens.repo.AuditRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端审计日志：记录并查询管理员的敏感操作。
 * 写入点在各管理动作完成后；查询仅管理员可用。
 */
@Service
public class AuditService {

    private final AuditRepository audits;

    public AuditService(AuditRepository audits) {
        this.audits = audits;
    }

    /** 记录一条管理员操作。失败不影响主流程（审计尽力而为）。 */
    @Transactional
    public void log(UserEntity admin, String action, String target, String detail) {
        try {
            AuditEntity a = new AuditEntity();
            a.setAdminId(admin.getId());
            a.setAdminName(admin.getNickname() == null ? admin.getUsername() : admin.getNickname());
            a.setAction(action);
            a.setTarget(truncate(target, 80));
            a.setDetail(truncate(detail, 300));
            a.setCreatedAt(System.currentTimeMillis());
            audits.save(a);
        } catch (Exception ignored) {
            /* 审计写失败不阻塞业务 */
        }
    }

    /** 最近 100 条审计流水（仅管理员）。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UserEntity caller) {
        if (caller == null || !"admin".equals(caller.getRole())) {
            throw ApiException.forbidden("仅管理员可查看审计日志");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (AuditEntity a : audits.findTop100ByOrderByCreatedAtDesc()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("adminName", a.getAdminName());
            m.put("action", a.getAction());
            m.put("target", a.getTarget());
            m.put("detail", a.getDetail());
            m.put("createdAt", a.getCreatedAt());
            out.add(m);
        }
        return out;
    }

    private static String truncate(String s, int n) {
        if (s == null) return null;
        return s.length() <= n ? s : s.substring(0, n);
    }
}
