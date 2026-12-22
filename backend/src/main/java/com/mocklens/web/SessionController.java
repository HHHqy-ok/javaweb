package com.mocklens.web;

import com.mocklens.dto.AnswerRequest;
import com.mocklens.dto.StartRequest;
import com.mocklens.service.InterviewService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 所有接口都以登录用户为边界：uid 由 AuthInterceptor 校验令牌后写入。
 */
@RestController
@RequestMapping("/api/sessions")
public class SessionController {

    private final InterviewService service;

    public SessionController(InterviewService service) {
        this.service = service;
    }

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> start(@Valid @RequestBody StartRequest req,
                                                     HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.start(req, uid(http)));
    }

    /**
     * 训练档案分页。page 从 0 开始，size 默认 8。
     * 返回 { items, total, page, size, pages, trend }。
     */
    @GetMapping
    public Map<String, Object> history(@RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "8") int size,
                                       HttpServletRequest http) {
        return service.history(page, size, uid(http));
    }

    @GetMapping("/{id}")
    public Map<String, Object> session(@PathVariable String id, HttpServletRequest http) {
        return service.session(id, uid(http));
    }

    @PostMapping("/{id}/answers")
    public Map<String, Object> answer(@PathVariable String id, @RequestBody AnswerRequest req,
                                      HttpServletRequest http) {
        return service.answer(id, req, uid(http));
    }

    @PostMapping("/{id}/finish")
    public Map<String, Object> finish(@PathVariable String id, HttpServletRequest http) {
        return service.finish(id, uid(http));
    }

    @GetMapping("/{id}/report")
    public Map<String, Object> report(@PathVariable String id, HttpServletRequest http) {
        return service.report(id, uid(http));
    }

    /** 弱项专练：按本场最低的两维重新组卷，直接返回一场新会话。 */
    @PostMapping("/{id}/retrain")
    public ResponseEntity<Map<String, Object>> retrain(@PathVariable String id,
                                                       @RequestParam(defaultValue = "4") int count,
                                                       HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.retrain(id, Math.max(3, Math.min(10, count)), uid(http)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, HttpServletRequest http) {
        service.delete(id, uid(http));
        return ResponseEntity.noContent().build();
    }

    /** 逐轮对话记录：按题目分组，每轮含问题、原话、用时与覆盖率，复盘与申诉用。 */
    @GetMapping("/{id}/transcript")
    public Map<String, Object> transcript(@PathVariable String id, HttpServletRequest http) {
        return service.transcript(id, uid(http));
    }

    /** 审计卡导出：服务端生成 markdown 文本，与前端审计卡同口径。 */
    @GetMapping("/{id}/export")
    public Map<String, Object> export(@PathVariable String id, HttpServletRequest http) {
        return service.exportCard(id, uid(http));
    }
}
