package com.mocklens.web;

import com.mocklens.service.ResumeService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 简历上传解析：上传文件或粘贴文本，返回技能命中、推荐岗位与推荐题目。
 * 两个入口共用同一套分析逻辑，PDF 不便解析时用粘贴框兜底。
 */
@RestController
@RequestMapping("/api/resume")
public class ResumeController {

    private final ResumeService service;

    public ResumeController(ResumeService service) {
        this.service = service;
    }

    @PostMapping(value = "/parse", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> parse(@RequestParam("file") MultipartFile file) {
        return service.parse(file);
    }

    @PostMapping("/parse-text")
    public Map<String, Object> parseText(@RequestBody Map<String, String> body) {
        return service.parseText(body.get("text"), body.get("fileName"));
    }
}
