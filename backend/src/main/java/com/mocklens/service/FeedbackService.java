package com.mocklens.service;

import com.mocklens.common.ApiException;
import com.mocklens.domain.FeedbackEntity;
import com.mocklens.domain.UserEntity;
import com.mocklens.repo.FeedbackRepository;
import com.mocklens.repo.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 用户反馈：学员提交、管理员处理并回复，学员可查看处理结果——双向闭环。 */
@Service
public class FeedbackService {

    private final FeedbackRepository feedback;
    private final UserRepository users;
    private final AuditService audit;

    public FeedbackService(FeedbackRepository feedback, UserRepository users, AuditService audit) {
        this.feedback = feedback;
        this.users = users;
        this.audit = audit;
    }

    @Transactional
    public Map<String, Object> submit(String uid, String content, String contact) {
        if (content == null || content.isBlank()) throw ApiException.badRequest("反馈内容不能为空");
        if (content.length() > 1000) throw ApiException.badRequest("反馈最长 1000 字");
        FeedbackEntity f = new FeedbackEntity();
        f.setOwnerId(uid);
        f.setContent(content.trim());
        if (contact != null && !contact.isBlank()) f.setContact(contact.trim());
        f.setCreatedAt(System.currentTimeMillis());
        feedback.save(f);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", f.getId());
        out.put("submittedAt", f.getCreatedAt());
        out.put("message", "已收到，管理员会在管理后台看到这条反馈");
        return out;
    }

    /** 管理员：最近 50 条反馈。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listForAdmin(UserEntity caller) {
        if (caller == null || !"admin".equals(caller.getRole())) {
            throw ApiException.forbidden("仅管理员可查看反馈");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (FeedbackEntity f : feedback.findTop50ByOrderByCreatedAtDesc()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", f.getId());
            m.put("ownerNickname", users.findById(f.getOwnerId()).map(UserEntity::getNickname).orElse("已注销"));
            m.put("content", f.getContent());
            m.put("contact", f.getContact());
            m.put("createdAt", f.getCreatedAt());
            m.put("status", f.getStatus());
            m.put("reply", f.getReply());
            m.put("handledAt", f.getHandledAt());
            out.add(m);
        }
        return out;
    }

    /** 管理员处理反馈：标记状态并回复，学员端同步可见。 */
    @Transactional
    public Map<String, Object> handle(UserEntity caller, Long id, String status, String reply) {
        if (caller == null || !"admin".equals(caller.getRole())) {
            throw ApiException.forbidden("仅管理员可处理反馈");
        }
        String st = status == null ? "DONE" : status.trim();
        if (!List.of("DONE", "IGNORED").contains(st)) {
            throw ApiException.badRequest("状态只支持 DONE（已处理）或 IGNORED（已忽略）");
        }
        if (reply == null || reply.isBlank()) throw ApiException.badRequest("请填写处理意见");
        if (reply.length() > 300) throw ApiException.badRequest("处理意见最多 300 字");
        FeedbackEntity f = feedback.findById(id)
                .orElseThrow(() -> ApiException.notFound("反馈不存在"));
        f.setStatus(st);
        f.setReply(reply.trim());
        f.setHandledAt(System.currentTimeMillis());
        feedback.save(f);
        String ownerNick = users.findById(f.getOwnerId()).map(UserEntity::getNickname).orElse("已注销");
        audit.log(caller, "FEEDBACK_HANDLE", "反馈#" + id + "（" + ownerNick + "）",
                st + "：" + reply.trim());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", f.getId());
        out.put("status", f.getStatus());
        out.put("reply", f.getReply());
        out.put("handledAt", f.getHandledAt());
        out.put("message", "已处理，学员可在自己的反馈记录里看到回复");
        return out;
    }

    /** 学员查看自己提交的反馈与处理结果。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> mine(String uid) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (FeedbackEntity f : feedback.findByOwnerIdOrderByCreatedAtDesc(uid)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", f.getId());
            m.put("content", f.getContent());
            m.put("createdAt", f.getCreatedAt());
            m.put("status", f.getStatus());
            m.put("reply", f.getReply());
            m.put("handledAt", f.getHandledAt());
            out.add(m);
        }
        return out;
    }
}
