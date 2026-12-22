package com.mocklens.service;

import com.mocklens.common.ApiException;
import com.mocklens.domain.MistakeEntity;
import com.mocklens.domain.SessionEntity;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.repo.MistakeRepository;
import com.mocklens.repo.SessionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 错题本：把「练习中反复缺失的考点」沉淀成可复习的清单。
 * 从最近 N 场已结束场次的报告逐题抽取缺失考点，按 学员+题目 合并（取并集）；
 * 补练后不再缺失的题自动标记已掌握，也支持学员手动标记。
 */
@Service
public class MistakeService {

    private final MistakeRepository mistakes;
    private final SessionRepository sessions;
    private final InterviewService interviews;
    private final KnowledgeBaseService kb;
    private final ObjectMapper mapper;

    /** 同步时最多回看的已完成场次数，控制成本。 */
    private static final int SYNC_SESSIONS = 10;

    public MistakeService(MistakeRepository mistakes, SessionRepository sessions,
                          InterviewService interviews, KnowledgeBaseService kb, ObjectMapper mapper) {
        this.mistakes = mistakes;
        this.sessions = sessions;
        this.interviews = interviews;
        this.kb = kb;
        this.mapper = mapper;
    }

    /** 从最近场次报告同步缺失考点到错题本。 */
    @Transactional
    public Map<String, Object> sync(String uid) {
        List<SessionEntity> finished = sessions.findByOwnerIdAndStatusOrderByStartedAtDesc(uid, "FINISHED");
        int scanned = 0;
        int updated = 0;
        for (SessionEntity s : finished) {
            if (scanned >= SYNC_SESSIONS) break;
            scanned++;
            Map<String, Object> report;
            try {
                report = interviews.report(s.getId(), uid);
            } catch (Exception e) {
                continue; // 单场报告异常不阻塞整体同步
            }
            Object evd = report.get("evidence");
            if (!(evd instanceof List<?> list)) continue;
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> ev)) continue;
                Object missing = ev.get("missing");
                String qid = String.valueOf(ev.get("qid"));
                if (qid == null || qid.isBlank() || "null".equals(qid)) continue;
                Set<String> tags = new LinkedHashSet<>();
                if (missing instanceof List<?> ml) {
                    for (Object t : ml) if (t != null && !String.valueOf(t).isBlank()) tags.add(String.valueOf(t));
                }
                MistakeEntity m = mistakes.findByOwnerIdAndQid(uid, qid).orElseGet(() -> {
                    MistakeEntity n = new MistakeEntity();
                    n.setOwnerId(uid);
                    n.setQid(qid);
                    n.setCreatedAt(System.currentTimeMillis());
                    return n;
                });
                if (tags.isEmpty()) {
                    // 该题本轮不再缺考点：自动标记已掌握。
                    // 高分提前换题后，首答即满覆盖的题也会走到这里（此前只有旧错题会命中），
                    // 新建实体必须补齐非空列（question_text），否则插入直接 500。
                    if (!m.isMastered()) {
                        m.setPos(s.getPositionId());
                        Object q0 = ev.get("q");
                        String qText = q0 == null ? "" : String.valueOf(q0);
                        m.setQuestionText(qText.isBlank() ? "(题干缺失)" : qText);
                        kb.question(qid).ifPresent(qq -> m.setRef(qq.ref()));
                        m.setMastered(true);
                        m.setUpdatedAt(System.currentTimeMillis());
                        mistakes.save(m);
                        updated++;
                    }
                    continue;
                }
                Set<String> merged = new LinkedHashSet<>(splitTags(m.getMissingTags()));
                merged.addAll(tags);
                boolean changed = !merged.equals(splitTags(m.getMissingTags())) || !tags.equals(splitTags(m.getMissingTags()));
                m.setPos(s.getPositionId());
                Object q = ev.get("q");
                if (q != null) m.setQuestionText(String.valueOf(q));
                kb.question(qid).ifPresent(qq -> m.setRef(qq.ref()));
                m.setMissingTags(String.join(",", merged));
                m.setMastered(false);
                m.setUpdatedAt(System.currentTimeMillis());
                mistakes.save(m);
                if (changed) updated++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scanned", scanned);
        out.put("updated", updated);
        out.put("total", mistakes.findByOwnerIdOrderByUpdatedAtDesc(uid).size());
        out.put("syncedAt", System.currentTimeMillis());
        return out;
    }

    /** 错题列表：可按掌握状态与岗位过滤。 */
    @Transactional(readOnly = true)
    public Map<String, Object> list(String uid, Boolean mastered, String pos) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (MistakeEntity m : mistakes.findByOwnerIdOrderByUpdatedAtDesc(uid)) {
            if (mastered != null && m.isMastered() != mastered) continue;
            if (pos != null && !pos.isBlank() && !pos.equals(m.getPos())) continue;
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", m.getId());
            it.put("qid", m.getQid());
            it.put("pos", m.getPos());
            it.put("q", m.getQuestionText());
            it.put("missing", splitTags(m.getMissingTags()));
            it.put("ref", m.getRef());
            it.put("mastered", m.isMastered());
            it.put("updatedAt", m.getUpdatedAt());
            items.add(it);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", items.size());
        return out;
    }

    /** 汇总：总数、已掌握、按岗位分布——复习优先级一目了然。 */
    @Transactional(readOnly = true)
    public Map<String, Object> summary(String uid) {
        List<MistakeEntity> all = mistakes.findByOwnerIdOrderByUpdatedAtDesc(uid);
        Map<String, Integer> byPos = new TreeMap<>();
        int masteredN = 0;
        for (MistakeEntity m : all) {
            if (m.isMastered()) masteredN++;
            String p = m.getPos() == null ? "unknown" : m.getPos();
            byPos.merge(p, 1, Integer::sum);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", all.size());
        out.put("mastered", masteredN);
        out.put("unmastered", all.size() - masteredN);
        out.put("byPos", byPos);
        return out;
    }

    /** 标记/取消已掌握。 */
    @Transactional
    public Map<String, Object> master(String uid, Long id, boolean flag) {
        MistakeEntity m = mistakes.findById(id)
                .orElseThrow(() -> ApiException.notFound("错题条目不存在"));
        if (!m.getOwnerId().equals(uid)) throw ApiException.forbidden("只能操作自己的错题本");
        m.setMastered(flag);
        m.setUpdatedAt(System.currentTimeMillis());
        mistakes.save(m);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("mastered", flag);
        return out;
    }

    private static List<String> splitTags(String csv) {
        List<String> out = new ArrayList<>();
        if (csv != null && !csv.isBlank()) {
            for (String t : csv.split(",")) if (!t.isBlank()) out.add(t.trim());
        }
        return out;
    }
}
