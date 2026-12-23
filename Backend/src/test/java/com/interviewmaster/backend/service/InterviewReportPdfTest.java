package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.support.TestFeatureProperties;
import com.interviewmaster.backend.util.RedisUtil;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * UIX02-BE-01 回归：报告 PDF 导出对空维度分数（证据不足）、真实 0 分、
 * 缺失/无效 maxScore 与混合维度的渲染，以及导出权限边界。
 */
@ExtendWith(MockitoExtension.class)
class InterviewReportPdfTest {

    private static final long SESSION_ID = 500112L;
    private static final long OWNER_ID = 7L;

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private ListOperations<String, String> listOperations;

    @Mock
    private InterviewSessionMapper interviewSessionMapper;

    @Mock
    private InterviewMessageMapper interviewMessageMapper;

    @Mock
    private QuestionMapper questionMapper;

    @Mock
    private DeepSeekService deepSeekService;

    @Mock
    private RedisUtil redisUtil;

    @Mock
    private CheckinService checkinService;

    @Mock
    private UserMapper userMapper;

    @Mock
    private ResumeOptimizationMapper resumeOptimizationMapper;

    @Mock
    private ApplicationContext applicationContext;

    private InterviewService interviewService;

    @BeforeEach
    void setUp() {
        lenient().when(checkinService.getContinuousDays(anyLong())).thenReturn(0);
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper,
                interviewMessageMapper, questionMapper, deepSeekService, new ObjectMapper(), redisUtil,
                checkinService, userMapper, resumeOptimizationMapper, applicationContext,
                TestFeatureProperties.allEnabled());
    }

    private void stubExportSession(long ownerId, String evaluationJson) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", SESSION_ID);
        row.put("user_id", ownerId);
        row.put("title", "Java 后端工程师 - 模拟面试");
        row.put("difficulty", 1);
        row.put("focus", 1);
        row.put("started_at", "2026-12-18T10:00:00");
        row.put("evaluation", evaluationJson);
        lenient().when(interviewSessionMapper.selectSessionById(SESSION_ID)).thenReturn(row);
        Map<Object, Object> session = new HashMap<>();
        session.put("id", String.valueOf(SESSION_ID));
        session.put("userId", String.valueOf(ownerId));
        session.put("status", "FINISHED");
        lenient().when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        lenient().when(hashOperations.entries(anyString())).thenReturn(session);
        lenient().when(stringRedisTemplate.opsForList()).thenReturn(listOperations);
        lenient().when(listOperations.range(anyString(), anyLong(), anyLong())).thenReturn(List.of());
        lenient().when(interviewMessageMapper.selectMessagesBySessionId(SESSION_ID)).thenReturn(List.of());
    }

    private String exportText(long userId, String evaluationJson) throws IOException {
        stubExportSession(OWNER_ID, evaluationJson);
        byte[] pdf = interviewService.generateReportPdf(userId, SESSION_ID);
        assertTrue(pdf.length > 4);
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
        try (PDDocument doc = PDDocument.load(pdf)) {
            assertTrue(doc.getNumberOfPages() >= 1);
            return new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
        }
    }

    @Test
    void pdf_export_renders_normal_scores_comments_and_sections() throws IOException {
        String evaluation = """
                {
                  "totalScore": 64,
                  "summary": "整体表现稳定，基础扎实。",
                  "dimensions": [
                    {"name": "Java 基础", "score": 13, "maxScore": 20, "comment": "概念清晰", "evidenceInsufficient": false},
                    {"name": "项目经验", "score": 18, "maxScore": 20, "comment": "有真实案例"}
                  ],
                  "highlights": "亮点一",
                  "improvements": "改进一",
                  "suggestion": "建议一"
                }
                """;

        String text = exportText(OWNER_ID, evaluation);

        assertTrue(text.contains("面试评估报告"));
        assertTrue(text.contains("Java 后端工程师 - 模拟面试"));
        assertTrue(text.contains("64 / 100"));
        assertTrue(text.contains("Java 基础 13/20"));
        assertTrue(text.contains("项目经验 18/20"));
        assertTrue(text.contains("概念清晰"));
        assertTrue(text.contains("整体表现稳定"));
        assertTrue(text.contains("亮点"));
        assertTrue(text.contains("改进方向"));
        assertFalse(text.contains("null"));
    }

    @Test
    void pdf_export_renders_null_score_dimension_as_unknown() throws IOException {
        // 对齐隔离场次 500112：证据不足维度 score=null、evidenceInsufficient=true，总分 35
        String evaluation = """
                {
                  "totalScore": 35,
                  "summary": "回答轮次较少，部分维度证据不足。",
                  "dimensions": [
                    {"name": "技术深度", "score": null, "maxScore": 20, "comment": "有效作答不足，暂不评分", "evidenceInsufficient": true},
                    {"name": "沟通表达", "score": 10, "maxScore": 20, "comment": "表达清晰"}
                  ],
                  "improvements": "补充项目细节"
                }
                """;

        String text = exportText(OWNER_ID, evaluation);

        assertTrue(text.contains("35 / 100"));
        assertTrue(text.contains("技术深度 \u2014/20 \u8bc1\u636e\u4e0d\u8db3"));
        assertTrue(text.contains("有效作答不足，暂不评分"));
        assertTrue(text.contains("沟通表达 10/20"));
        assertFalse(text.contains("null"));
        assertFalse(text.contains("技术深度 0/20"));
        assertFalse(text.contains("技术深度 0/"));
    }

    @Test
    void pdf_export_renders_real_zero_score_as_zero() throws IOException {
        String evaluation = """
                {
                  "totalScore": 40,
                  "dimensions": [
                    {"name": "算法基础", "score": 0, "maxScore": 20, "comment": "未作答", "evidenceInsufficient": false},
                    {"name": "沟通表达", "score": 12, "maxScore": 20}
                  ]
                }
                """;

        String text = exportText(OWNER_ID, evaluation);

        assertTrue(text.contains("算法基础 0/20"));
        assertTrue(text.contains("沟通表达 12/20"));
        assertFalse(text.contains("证据不足"));
        assertFalse(text.contains("null"));
    }

    @Test
    void pdf_export_handles_missing_or_invalid_max_score_without_percentage() throws IOException {
        String evaluation = """
                {
                  "totalScore": 50,
                  "dimensions": [
                    {"name": "维度甲", "score": 12, "maxScore": null},
                    {"name": "维度乙", "score": 8, "maxScore": 0},
                    {"name": "维度丙", "score": 5, "maxScore": -10}
                  ]
                }
                """;

        String text = exportText(OWNER_ID, evaluation);

        assertTrue(text.contains("维度甲 12/\u2014"));
        assertTrue(text.contains("维度乙 8/\u2014"));
        assertTrue(text.contains("维度丙 5/\u2014"));
        assertFalse(text.contains("null"));
        assertFalse(text.contains("/0"));
        assertFalse(text.contains("证据不足"));
    }

    @Test
    void pdf_export_handles_mixed_dimensions_and_evidence_flag() throws IOException {
        String evaluation = """
                {
                  "totalScore": 48,
                  "summary": "混合维度样例",
                  "dimensions": [
                    {"name": "Java 基础", "score": 16, "maxScore": 20, "comment": "基础扎实"},
                    {"name": "技术深度", "score": null, "maxScore": 20, "evidenceInsufficient": true},
                    {"name": "系统设计", "score": 7, "maxScore": 10, "evidenceInsufficient": true},
                    {"name": "算法基础", "score": 0, "maxScore": 20},
                    {"name": "项目经验", "score": 9, "maxScore": null}
                  ],
                  "improvements": "补充系统设计细节"
                }
                """;

        String text = exportText(OWNER_ID, evaluation);

        assertTrue(text.contains("48 / 100"));
        assertTrue(text.contains("Java 基础 16/20"));
        assertTrue(text.contains("技术深度 \u2014/20 \u8bc1\u636e\u4e0d\u8db3"));
        assertTrue(text.contains("系统设计 \u2014/10 \u8bc1\u636e\u4e0d\u8db3"));
        assertTrue(text.contains("算法基础 0/20"));
        assertTrue(text.contains("项目经验 9/\u2014"));
        assertFalse(text.contains("null"));
        assertFalse(text.contains("系统设计 7/10"));
        assertTrue(text.contains("补充系统设计细节"));
    }

    @Test
    void pdf_export_rejects_other_users_report() {
        stubExportSession(OWNER_ID, "{\"totalScore\":35,\"dimensions\":[]}");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.generateReportPdf(OWNER_ID + 1, SESSION_ID));

        assertEquals(403, ex.getCode());
    }

    @Test
    void pdf_export_rejects_unauthenticated_request() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> interviewService.generateReportPdf(null, SESSION_ID));

        assertEquals(401, ex.getCode());
    }
}
