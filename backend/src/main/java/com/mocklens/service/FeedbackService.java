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

/** 用户反馈：学员提交，管理员在后台统一查看。 */
@Service
public class FeedbackService {

    private final FeedbackRepository feedback;
    private final UserRepository users;

    public FeedbackService(FeedbackRepository feedback, UserRepository users) {
        this.feedback = feedback;
        this.users = users;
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
            out.add(m);
        }
        return out;
    }
}
