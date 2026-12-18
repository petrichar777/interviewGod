package com.interviewmaster.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.mapper.InterviewMessageMapper;
import com.interviewmaster.backend.mapper.QuestionMapper;
import com.interviewmaster.backend.mapper.InterviewSessionMapper;
import com.interviewmaster.backend.mapper.ResumeOptimizationMapper;
import com.interviewmaster.backend.mapper.UserMapper;
import com.interviewmaster.backend.model.InterviewScene;
import com.interviewmaster.backend.model.dto.response.SessionStageFlow;
import com.interviewmaster.backend.support.TestFeatureProperties;
import com.interviewmaster.backend.util.RedisUtil;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * T-05 场景字段 / T-07 开场说明的验收测试。
 */
@ExtendWith(MockitoExtension.class)
class SceneAndOpeningTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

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
        interviewService = new InterviewService(stringRedisTemplate, interviewSessionMapper, interviewMessageMapper, questionMapper,
                deepSeekService, new ObjectMapper(), redisUtil, checkinService, userMapper,
                resumeOptimizationMapper, applicationContext, TestFeatureProperties.allEnabled());
    }

    // ── T-05 场景归一化 ──

    @Test
    @DisplayName("T-05：缺省场景回落 中级/一面/空公司")
    void scene_defaults() {
        InterviewScene scene = InterviewScene.of(null, " ", null);
        assertEquals(InterviewScene.LEVEL_MID, scene.getLevel());
        assertEquals(InterviewScene.ROUND_FIRST, scene.getRound());
        assertNull(scene.getCompany());
        assertEquals("中级 · 一面", scene.summary());
        assertEquals("目标职级：中级；面试轮次：一面；目标公司：未指定", scene.describe());
    }

    @Test
    @DisplayName("T-05：非法职级/轮次被拒绝并回落默认，合法值原样保留")
    void scene_normalizes_illegal_values() {
        InterviewScene fallback = InterviewScene.of("PRINCIPAL", "FOURTH", null);
        assertEquals(InterviewScene.LEVEL_MID, fallback.getLevel());
        assertEquals(InterviewScene.ROUND_FIRST, fallback.getRound());

        InterviewScene scene = InterviewScene.of("senior", "third", "  字节   跳动 ");
        assertEquals(InterviewScene.LEVEL_SENIOR, scene.getLevel());
        assertEquals(InterviewScene.ROUND_THIRD, scene.getRound());
        assertEquals("字节 跳动", scene.getCompany());
        assertEquals("高级 · 三面 · 字节 跳动", scene.summary());
        assertTrue(scene.describe().contains("目标公司：字节 跳动"));
        assertFalse(scene.describe().contains("真题"));
    }

    @Test
    @DisplayName("T-05：公司名超长截断，不抛异常")
    void scene_truncates_long_company() {
        String longName = "某".repeat(100);
        InterviewScene scene = InterviewScene.of("MID", "FIRST", longName);
        assertEquals(64, scene.getCompany().length());
    }

    // ── T-07 开场说明 ──

    @Test
    @DisplayName("T-07：开场阶段说明与阶段进度条同源（6 轮 / 15-25 分钟）")
    void opening_plan_matches_stage_flow() {
        SessionStageFlow flow = interviewService.buildStageFlow("COMPREHENSIVE", List.of());
        String plan = interviewService.buildOpeningPlan("COMPREHENSIVE", flow);
        assertEquals(6, flow.getExpectedTurns());
        assertTrue(plan.contains("约 6 轮"), plan);
        assertTrue(plan.contains("15-25 分钟"), plan);
        assertTrue(plan.contains("反问收尾"), plan);
    }

    @Test
    @DisplayName("T-07：算法模式按步数而非轮次描述")
    void opening_plan_algorithm_uses_steps() {
        SessionStageFlow flow = interviewService.buildStageFlow("ALGORITHM",
                List.of("朴素解法", "优化思路", "复杂度", "边界", "变式"));
        String plan = interviewService.buildOpeningPlan("ALGORITHM", flow);
        assertTrue(plan.contains("5 步"), plan);
        assertTrue(plan.contains("20-35 分钟"), plan);
    }

    @Test
    @DisplayName("T-07：模型输出的列表符号/标题/加粗被剥离为一段自然语言")
    void sanitize_opening_strips_markdown() {
        String raw = "我是本场面试官。\n\n1. 本场分三段：自我介绍、追问、反问。\n"
                + "- 预计约 6 轮，15-25 分钟。\n### 第一问\n**请做一下自我介绍。**";
        String cleaned = interviewService.sanitizeOpening(raw);
        assertFalse(cleaned.contains("1."), cleaned);
        assertFalse(cleaned.contains("- "), cleaned);
        assertFalse(cleaned.contains("#"), cleaned);
        assertFalse(cleaned.contains("**"), cleaned);
        assertFalse(cleaned.contains("\n"), cleaned);
        assertTrue(cleaned.contains("请做一下自我介绍"));
    }

    @Test
    @DisplayName("T-07：空内容降级返回 null，由调用方回到模板路径")
    void sanitize_opening_returns_null_for_blank() {
        assertNull(interviewService.sanitizeOpening("   \n  "));
        assertNull(interviewService.sanitizeOpening(null));
    }

    // ── T-08 点评拆分 ──

    @Test
    @DisplayName("T-08：助手消息抽出点评段，问题段与总结段不混入")
    void extract_review_content_splits_sections() {
        String content = "### 回答点评\n结论：分片键选择合理，但没提数据倾斜。\n\n### 下一问\n如果某个分片成为热点你会怎么办？";
        assertEquals("结论：分片键选择合理，但没提数据倾斜。",
                interviewService.extractReviewContent("assistant", content));

        String lastTurn = "### 回答点评\n整体结构清晰。\n\n### 面试总结\n本场模拟面试已完成。";
        assertEquals("整体结构清晰。", interviewService.extractReviewContent("assistant", lastTurn));
    }

    @Test
    @DisplayName("T-08：无点评段/非助手消息返回 null，历史消息由前端回退切分")
    void extract_review_content_returns_null_when_absent() {
        assertNull(interviewService.extractReviewContent("assistant", "请先做一下自我介绍。"));
        assertNull(interviewService.extractReviewContent("user", "### 回答点评\n不该解析用户消息"));
        assertNull(interviewService.extractReviewContent("assistant", "### 回答点评\n\n### 下一问\n继续"));
        assertNull(interviewService.extractReviewContent("assistant", null));
    }
}
