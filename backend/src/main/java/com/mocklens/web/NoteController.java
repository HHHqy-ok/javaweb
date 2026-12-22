package com.mocklens.web;

import com.mocklens.service.NoteService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 学习笔记接口。 */
@RestController
@RequestMapping("/api/notes")
public class NoteController {

    private final NoteService notes;

    public NoteController(NoteService notes) {
        this.notes = notes;
    }

    @PostMapping
    public Map<String, Object> add(@RequestBody NoteReq req, HttpServletRequest http) {
        return notes.add(uid(http), req.content(), req.refQid(), req.refSessionId());
    }

    public record NoteReq(String content, String refQid, String refSessionId) {}

    @GetMapping
    public Map<String, Object> list(HttpServletRequest http) {
        return notes.list(uid(http));
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest http) {
        notes.delete(uid(http), id);
        return Map.of("deleted", id);
    }

    private static String uid(HttpServletRequest req) {
        return (String) req.getAttribute("uid");
    }
}
