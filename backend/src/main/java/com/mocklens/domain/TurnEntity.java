package com.mocklens.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** 一轮作答：一题可能因为追问产生多轮，报告按题合并。 */
@Entity
@Table(name = "interview_turn", indexes = @Index(name = "idx_turn_session", columnList = "sessionId"))
public class TurnEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String sessionId;

    @Column(nullable = false, length = 40)
    private String qid;

    /** 0 表示首次作答，1/2 表示第几次追问 */
    private int round;

    @Column(length = 600)
    private String questionText;

    @Column(columnDefinition = "text")
    private String answerText;

    private long durationMs;

    /** 分析结果快照，保证报告与当时的口径一致 */
    @Column(columnDefinition = "text")
    private String analysisJson;

    private long createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }
    public String getQid() { return qid; }
    public void setQid(String qid) { this.qid = qid; }
    public int getRound() { return round; }
    public void setRound(int round) { this.round = round; }
    public String getQuestionText() { return questionText; }
    public void setQuestionText(String questionText) { this.questionText = questionText; }
    public String getAnswerText() { return answerText; }
    public void setAnswerText(String answerText) { this.answerText = answerText; }
    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }
    public String getAnalysisJson() { return analysisJson; }
    public void setAnalysisJson(String analysisJson) { this.analysisJson = analysisJson; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}
