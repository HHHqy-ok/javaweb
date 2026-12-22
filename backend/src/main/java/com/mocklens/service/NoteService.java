package com.mocklens.service;

import com.mocklens.common.ApiException;
import com.mocklens.domain.NoteEntity;
import com.mocklens.repo.NoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 学习笔记：练完随手记，可关联题目与场次。 */
@Service
public class NoteService {

    private final NoteRepository notes;

    public NoteService(NoteRepository notes) {
        this.notes = notes;
    }

    @Transactional
    public Map<String, Object> add(String uid, String content, String refQid, String refSessionId) {
        if (content == null || content.isBlank()) throw ApiException.badRequest("笔记内容不能为空");
        if (content.length() > 2000) throw ApiException.badRequest("笔记最长 2000 字");
        NoteEntity n = new NoteEntity();
        n.setOwnerId(uid);
        n.setContent(content.trim());
        if (refQid != null && !refQid.isBlank()) n.setRefQid(refQid);
        if (refSessionId != null && !refSessionId.isBlank()) n.setRefSessionId(refSessionId);
        n.setCreatedAt(System.currentTimeMillis());
        notes.save(n);
        return view(n);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(String uid) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (NoteEntity n : notes.findByOwnerIdOrderByCreatedAtDesc(uid)) items.add(view(n));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", items.size());
        return out;
    }

    @Transactional
    public void delete(String uid, Long id) {
        NoteEntity n = notes.findById(id).orElseThrow(() -> ApiException.notFound("笔记不存在"));
        if (!n.getOwnerId().equals(uid)) throw ApiException.forbidden("只能删除自己的笔记");
        notes.delete(n);
    }

    private Map<String, Object> view(NoteEntity n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId());
        m.put("content", n.getContent());
        m.put("refQid", n.getRefQid());
        m.put("refSessionId", n.getRefSessionId());
        m.put("createdAt", n.getCreatedAt());
        return m;
    }
}
