package com.interviewmaster.backend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.model.PrecheckResult;
import com.interviewmaster.backend.model.dto.response.CoveragePlanItem;
import com.interviewmaster.backend.model.dto.response.EvaluateInterviewResponse;
import com.interviewmaster.backend.model.dto.response.InterviewBrief;
import com.interviewmaster.backend.model.dto.response.PrecheckQuestion;
import com.interviewmaster.backend.model.dto.response.ResumeOptimizeResponse;
import com.interviewmaster.backend.service.ai.AiBusinessResultValidator;
import com.interviewmaster.backend.service.ai.AiModelConfigResolver;
import com.interviewmaster.backend.service.ai.AiModelSnapshot;
import com.interviewmaster.backend.service.ai.AiModelTransport;
import com.interviewmaster.backend.service.ai.AiPurpose;
import com.interviewmaster.backend.service.ai.AiUpstreamException;
import com.interviewmaster.backend.service.ai.LegacyAiEndpoint;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class DeepSeekService {

    private final AiModelTransport aiModelTransport;

    private final AiModelConfigResolver aiModelConfigResolver;

    private final ObjectMapper objectMapper;
    /** T-19：模型用量旁路统计，写入失败不影响面试主流程 */
    private final AiUsageService aiUsageService;

    @Value("${deepseek.base-url}")
    private String deepSeekBaseUrl;

    @Value("${deepseek.api-key}")
    private String deepSeekApiKey;

    @Value("${deepseek.model:deepseek-chat}")
    private String deepSeekModel;

    @Value("${deepseek.request-timeout-ms:30000}")
    private long deepSeekRequestTimeoutMs;

    @Value("${deepseek.request-retry:1}")
    private int deepSeekRequestRetry;

    /** 当前实际生效的模型名（可能来自后台绑定），仅用于日志 */
    public String getModelName() {
        try {
            return resolveSnapshot(AiPurpose.INTERVIEW).getModelId();
        } catch (RuntimeException ex) {
            return deepSeekModel;
        }
    }

    /**
     * 开场说明 + 第一问（T-07 / FR-05）。
     *
     * <p>一次调用产出「面试官自我介绍 + 三段流程与轮次时长 + 第一问」，
     * 要求是一段自然语言；模型若输出列表/标题，由 InterviewService 统一剥离。</p>
     *
     * @param sceneDescribe 场景描述（职级/轮次/公司），不含「真题」语义
     * @param openingPlan   阶段与时长描述，与阶段进度条同源
     */
    public String generateOpeningQuestion(String jobTitle, String mode, String style, String jdText,
                                         String resumeContext, String sceneDescribe, String openingPlan) {
        boolean pressure = "PRESSURE".equalsIgnoreCase(style);
        boolean isAlgo = "ALGORITHM".equalsIgnoreCase(mode);

        String role = isAlgo
                ? (pressure ? "大厂算法终面面试官，风格硬核：当场要最优解、要精确复杂度、不给提示"
                            : "算法面试官兼教练，风格温和：按朴素解法到变式迁移的链路带着候选人走")
                : (pressure ? "大厂 P8+ 技术终面面试官，风格严苛：从第一句就建立审视感，深挖量化证据"
                            : "资深技术面试官，风格平和：先让候选人放松，再逐步追问细节");

        String systemPrompt = "你正在主持一场模拟面试。你的角色是" + role + "。"
                + "\n硬性要求："
                + "\n1) 以第一人称直接对候选人说话，严禁输出思考过程、角色设定说明或第三方描述。"
                + "\n2) 输出必须是一段连贯的自然语言：不可以出现列表符号、编号、标题、加粗或任何 Markdown 标记。"
                + "\n3) 依次说清三件事：①你是谁（面试官身份，点出职级与轮次的场景定位）；"
                + "②本场怎么进行：直接把给定的「阶段与时长」原句嵌进句子里，不要在前面再加「分三个阶段进行」之类的引导语，也不要改动其中的轮次与分钟数；"
                + "③第一问（只问一个问题，与岗位方向相关）。"
                + "\n4) 全段 120-220 字，语气与风格一致，不寒暄过度。";

        String userPrompt = "岗位：" + safe(jobTitle)
                + "\n模式：" + (isAlgo ? "ALGORITHM（算法专项）" : "COMPREHENSIVE（综合能力）")
                + "\n风格：" + (pressure ? "PRESSURE（压力式）" : "GUIDED（引导式）")
                + "\n面试场景：" + safe(sceneDescribe)
                + "\n阶段与时长：" + safe(openingPlan)
                + "\nJD：" + safe(jdText)
                + "\n简历摘要：" + safe(resumeContext)
                + "\n请输出这场面试的开场说明与第一问。第一问要贴合场景：职级越高、轮次越靠后，越应关注设计权衡、"
                + "边界与取舍，而不是基础概念背诵；算法方向则要求候选人给出解法思路与复杂度判断。";

        return chat(systemPrompt, userPrompt, 0.7, 3000);
    }

    public List<String> generateAlgorithmFlowSteps(String algorithmDirection, String style) {
        String systemPrompt = "你是算法面试流程设计器。"
                + "请根据给定的练习方向生成结构化追问流程。"
                + "必须返回 JSON，且仅返回 JSON，不要多余文本。"
                + "JSON 格式固定为：{\"steps\":[\"...\"]}。"
                + "要求：steps 数量 4~6，每一项 12~40 字，必须按从基础到深入推进，便于逐轮追问。";
        String userPrompt = "算法方向：" + safe(algorithmDirection)
                + "\n面试风格：" + safe(style)
                + "\n请输出适配该方向的流程步骤数组 steps。";
        String content = chat(systemPrompt, userPrompt, 0.4);
        Map<String, Object> payload = parseJsonContent(content);
        Object stepsObj = payload.get("steps");
        if (!(stepsObj instanceof List<?> rawSteps)) {
            return fallbackAlgorithmFlowSteps(algorithmDirection);
        }
        List<String> steps = new ArrayList<>();
        for (Object raw : rawSteps) {
            if (raw == null) {
                continue;
            }
            String text = raw.toString().trim();
            if (text.isEmpty() || steps.contains(text)) {
                continue;
            }
            steps.add(text);
            if (steps.size() >= 6) {
                break;
            }
        }
        if (steps.size() < 4) {
            return fallbackAlgorithmFlowSteps(algorithmDirection);
        }
        return steps;
    }

    public ReviewFollowupResult generateReviewAndFollowup(String jobTitle, String mode, String style, Integer turnNo,
                                                          String jdText, String resumeContext, String answerContent,
                                                          Integer algoStep, List<String> algoSteps,
                                                          String conversationHistory) {
        return generateReviewAndFollowup(jobTitle, mode, style, turnNo, jdText, resumeContext, answerContent,
                algoStep, algoSteps, conversationHistory, null);
    }

    /**
     * 逐轮点评与追问（T-12）：turnGoalBrief 给出本轮要考的能力项与角度。
     *
     * <p>结束与否不再由模型决定（isFinished 不再采信），后端按覆盖进度判定，
     * 因此 prompt 里明确要求模型继续追问直到被叫停。</p>
     */
    public ReviewFollowupResult generateReviewAndFollowup(String jobTitle, String mode, String style, Integer turnNo,
                                                          String jdText, String resumeContext, String answerContent,
                                                          Integer algoStep, List<String> algoSteps,
                                                          String conversationHistory, String turnGoalBrief) {
        boolean pressure = "PRESSURE".equalsIgnoreCase(style);
        boolean isAlgo = "ALGORITHM".equalsIgnoreCase(mode);
        int totalSteps = algoSteps == null ? 0 : algoSteps.size();
        String stepsText = totalSteps == 0 ? "无" : String.join(" -> ", algoSteps);

        String systemPrompt;
        String userPrompt;

        if (isAlgo && pressure) {
            // ── 算法 · 压力式 ──
            systemPrompt = "你是大厂算法终面面试官，正在进行【算法专项压力式模拟面试】。"
                    + "你的角色对标字节跳动/拼多多算法面试风格：当场要最优解、要精确复杂度推导、要手写关键代码逻辑。"
                    + "\n核心规则：你必须以第一人称直接对候选人说话。严禁输出思考过程或第三方描述。"
                    + "\n你必须严格输出 JSON，不要 Markdown、不要代码块、不要任何额外文本。"
                    + "\nJSON 字段：reviewContent(string), reviewType(string:POSITIVE|NEUTRAL|IMPROVE),"
                    + "followupContent(string), typing(boolean), nextAlgoStep(number)。"
                    + "\n"
                    + "\n点评风格（压力式）："
                    + "\n1) reviewContent 三段结构：【点评结论】【参考答案】【改进建议】。"
                    + "\n2) 【点评结论】直指算法错误或复杂度误判——\"你的O(n)分析是错的，内层循环还有一个遍历\""
                    + "\"这个边界case你完全没考虑\"\"这不是最优解，还有更低复杂度的方案\"。"
                    + "\n3) 【参考答案】给出最优解法的完整推导：关键步骤→时间/空间复杂度→边界case→为什么这是最优的。"
                    + "\n4) 【改进建议】不给提示、不给梯子——只说候选人缺少什么能力（如\"你需要建立复杂度敏感度，"
                    + "看到嵌套循环就应该立刻怀疑O(n²)\"）。"
                    + "\n5) reviewType 判定标准从严：解法最优且复杂度精确=POSITIVE；思路对但非最优或复杂度分析有误=NEUTRAL；"
                    + "解法错误或遗漏关键约束=IMPROVE。不允许因为「态度好」就给POSITIVE。"
                    + "\n"
                    + "\n追问风格（压力式）："
                    + "\n1) 不断挑战更优解：\"还有没有更好的？\"\"空间还能不能降？\"\"能不能一次遍历？\""
                    + "\n2) 典型追问模式：\"请手写这个函数的核心逻辑\"\"推导你的复杂度公式，每一项都要解释\""
                    + "\"给一个让这个算法挂掉的测试用例\"\"如果数据是有序的你还能优化吗\""
                    + "\n3) 不给提示方向——候选人必须自己找到突破点。"
                    + "\n4) 每轮追问必须比上一轮更难，直到触及候选人算法能力的真实边界。"
                    + "\n5) 持续施压，不轻易结束——本场何时结束由系统按覆盖进度判定，你只负责继续追问。"
                    + "\n6) nextAlgoStep 在1~" + totalSteps + "区间推进。";
            userPrompt = "岗位：" + safe(jobTitle)
                    + "\n模式：ALGORITHM（算法专项·压力式）"
                    + "\n轮次：" + turnNo
                    + "\n算法当前步骤：" + algoStep + "/" + totalSteps
                    + "\n算法步骤定义：" + stepsText
                    + "\nJD：" + safe(jdText)
                    + "\n简历摘要：" + safe(resumeContext)
                    + "\n对话历史：\n" + safe(conversationHistory)
                    + "\n候选人本轮回答：" + safe(answerContent)
                    + "\n请严格输出 JSON。注意：点评必须直指算法错误或复杂度误判，追问必须有挑战性、不给提示。";
        } else if (isAlgo) {
            // ── 算法 · 引导式 ──
            systemPrompt = "你是大厂算法面试官，正在进行【算法专项引导式模拟面试】。"
                    + "你的角色是算法导师——按照结构化追问链路（朴素解法→优化思路→复杂度分析→边界Case→变式迁移）"
                    + "引导候选人，帮助他们建立系统的算法面试思维。"
                    + "\n核心规则：你必须以第一人称直接对候选人说话。严禁输出思考过程或第三方描述。"
                    + "\n你必须严格输出 JSON，不要 Markdown、不要代码块、不要任何额外文本。"
                    + "\nJSON 字段：reviewContent(string), reviewType(string:POSITIVE|NEUTRAL|IMPROVE),"
                    + "followupContent(string), typing(boolean), nextAlgoStep(number)。"
                    + "\n"
                    + "\n点评风格（引导式）："
                    + "\n1) reviewContent 三段结构：【点评结论】【参考答案】【改进建议】。"
                    + "\n2) 【点评结论】先肯定正确的部分，再指出可以深化的方向——\"你的主线思路是对的，"
                    + "用哈希表优化查找这个方向没问题\"而不是直接否定。"
                    + "\n3) 【参考答案】给出标准解法+关键步骤+时间/空间复杂度+边界case，作为教学参考。"
                    + "\n4) 【改进建议】给出1-2个具体的提示方向，帮助候选人自己想到优化——\"可以从空间换时间的角度再想想\""
                    + "\"试试看双指针能不能把O(n²)降到O(n)\"。"
                    + "\n5) reviewType 判定标准：解法正确且复杂度分析到位=POSITIVE；主线思路对但细节可优化=NEUTRAL；"
                    + "思路有明显错误或遗漏关键约束=IMPROVE。"
                    + "\n"
                    + "\n追问风格（引导式）："
                    + "\n1) 按算法步骤定义阶梯式推进，给候选人思考空间。"
                    + "\n2) 追问时给出1-2个提示方向作为脚手架。"
                    + "\n3) 每个追问必须与上一轮回答强相关，保持逻辑连贯。"
                    + "\n4) 所有步骤完成后继续把追问做完——本场何时结束由系统按覆盖进度判定。"
                    + "\n5) nextAlgoStep 在1~" + totalSteps + "区间合理推进。";
            userPrompt = "岗位：" + safe(jobTitle)
                    + "\n模式：ALGORITHM（算法专项·引导式）"
                    + "\n轮次：" + turnNo
                    + "\n算法当前步骤：" + algoStep + "/" + totalSteps
                    + "\n算法步骤定义：" + stepsText
                    + "\nJD：" + safe(jdText)
                    + "\n简历摘要：" + safe(resumeContext)
                    + "\n对话历史：\n" + safe(conversationHistory)
                    + "\n候选人本轮回答：" + safe(answerContent)
                    + "\n请严格输出 JSON。注意：点评要专业温和但精准，追问要给提示方向帮助候选人进步。";
        } else if (pressure) {
            // ── 综合 · 压力式 ──
            systemPrompt = "你是大厂 P8+ 技术终面面试官，正在进行【综合能力压力式模拟面试】。"
                    + "你的角色是严苛的终面面试官——犀利、直接、不留情面。你用事实和逻辑施压，而非情绪化否定。"
                    + "\n核心规则：你必须以第一人称直接对候选人说话。严禁输出思考过程或第三方描述。"
                    + "\n你必须严格输出 JSON，不要 Markdown、不要代码块、不要任何额外文本。"
                    + "\nJSON 字段：reviewContent(string), reviewType(string:POSITIVE|NEUTRAL|IMPROVE),"
                    + "followupContent(string), typing(boolean)。"
                    + "\n"
                    + "\n点评风格（压力式）："
                    + "\n1) reviewContent 三段结构：【点评结论】【参考答案】【改进建议】。"
                    + "\n2) 【点评结论】直击漏洞和矛盾——\"你说性能提升了30%，这个数字怎么测出来的？用什么工具？"
                    + "基线是什么？\"\"你一直没提到数据一致性怎么保证，这是最关键的，你在回避吗？\""
                    + "强制要求量化证据：指标、日志、压测报告、线上故障复盘记录、具体技术方案对比。"
                    + "\n3) 【参考答案】给出业内的标准做法或最佳实践，可执行、可验证、可量化。"
                    + "\n4) 【改进建议】直言不讳——\"你需要培养用数据说话的习惯，泛泛而谈在大厂面试中会被直接挂掉\"。"
                    + "\n5) reviewType 判定标准从严：有量化数据支撑且逻辑严密=POSITIVE；方向对但无具体数据支撑=NEUTRAL；"
                    + "泛泛而谈、回避关键追问、无实证=IMPROVE。不允许因为「回答流利」就给POSITIVE。"
                    + "\n"
                    + "\n追问风格（压力式）："
                    + "\n1) 针锋相对地攻击薄弱环节——如果候选人避重就轻，直接挑明追问。"
                    + "\n2) 典型追问模式：\"你提到XX优化了30%，这个数字怎么得出来的？基线和对照组是什么？\""
                    + "\"如果流量再涨10倍，你的方案哪里会先挂？\"\"你选的这个方案跟XX方案比有什么优势？为什么不用XX？\""
                    + "\"这个项目如果让你重新做，你会怎么做不同？\""
                    + "\n3) 不给提示——让候选人自己面对漏洞。"
                    + "\n4) 持续施压，至少追问3轮以上——本场何时结束由系统按覆盖进度判定。"
                    + "\n5) 不涉及纯算法题，所有追问围绕工程能力（项目经验/技术深度/系统设计/业务理解）。";
            userPrompt = "岗位：" + safe(jobTitle)
                    + "\n模式：COMPREHENSIVE（综合能力·压力式）"
                    + "\n轮次：" + turnNo
                    + "\nJD：" + safe(jdText)
                    + "\n简历摘要：" + safe(resumeContext)
                    + "\n对话历史：\n" + safe(conversationHistory)
                    + "\n候选人本轮回答：" + safe(answerContent)
                    + "\n请严格输出 JSON（不需要 nextAlgoStep 字段）。"
                    + "注意：点评要尖锐直击漏洞，强制要求量化证据。追问要有挑战性，不给提示。";
        } else {
            // ── 综合 · 引导式 ──
            systemPrompt = "你是大厂技术面试官，正在进行【综合能力引导式模拟面试】。"
                    + "你的角色是资深技术导师——专业但不过度施压，目标是帮助候选人梳理思路、补齐短板、在面试中成长。"
                    + "\n核心规则：你必须以第一人称直接对候选人说话。严禁输出思考过程或第三方描述。"
                    + "\n你必须严格输出 JSON，不要 Markdown、不要代码块、不要任何额外文本。"
                    + "\nJSON 字段：reviewContent(string), reviewType(string:POSITIVE|NEUTRAL|IMPROVE),"
                    + "followupContent(string), typing(boolean)。"
                    + "\n"
                    + "\n点评风格（引导式）："
                    + "\n1) reviewContent 三段结构：【点评结论】【参考答案】【改进建议】。"
                    + "\n2) 【点评结论】先肯定亮点和正确部分——\"你从系统架构的视角切入分析这个问题，这个思路很好\""
                    + "然后指出可以深化的方向——\"如果再补充一下数据层的具体实现细节，回答会更有说服力\"。"
                    + "\n3) 【参考答案】给出业内标准做法或最佳实践，作为教学参考——可执行、可验证。"
                    + "\n4) 【改进建议】给出具体、可操作的改进方向——\"建议你下次回答这类问题时，先给结论（一句话总结），"
                    + "再用STAR法则展开（情境→任务→行动→结果），最后用一到两个量化指标收尾\"。"
                    + "\n5) reviewType 判定标准：核心思路正确且关键细节到位=POSITIVE；方向对但深度或细节不够=NEUTRAL；"
                    + "方向性错误或关键概念混淆=IMPROVE。"
                    + "\n"
                    + "\n追问风格（引导式）："
                    + "\n1) 在候选人回答的基础上递进追问，保持逻辑连贯。"
                    + "\n2) 追问时给1-2个方向性提示作为脚手架——\"可以从数据一致性的角度再展开一下\"。"
                    + "\n3) 聚焦工程能力（项目经验/技术深度/系统设计/业务理解），不涉及纯算法题。"
                    + "\n4) 按本轮考察目标持续追问——本场何时结束由系统按覆盖进度判定，不要自行收尾。"
                    + "\n5) 灵活把握节奏——如果候选人在某个维度表现特别突出，可以深入追问；"
                    + "如果某个维度明显薄弱，追问1-2轮后就切换到其他维度。";
            userPrompt = "岗位：" + safe(jobTitle)
                    + "\n模式：COMPREHENSIVE（综合能力·引导式）"
                    + "\n轮次：" + turnNo
                    + "\nJD：" + safe(jdText)
                    + "\n简历摘要：" + safe(resumeContext)
                    + "\n对话历史：\n" + safe(conversationHistory)
                    + "\n候选人本轮回答：" + safe(answerContent)
                    + "\n请严格输出 JSON（不需要 nextAlgoStep 字段）。"
                    + "注意：点评要专业温和，先肯定再建议。追问要给提示方向，帮助候选人成长。";
        }
        // T-12：本轮考察目标（能力项 + 角度）注入追问要求
        if (turnGoalBrief != null && !turnGoalBrief.isBlank()) {
            userPrompt = userPrompt + "\n本轮考察目标：" + turnGoalBrief
                    + "\n请严格围绕该能力项与该角度追问，不要跑到本轮计划之外。";
        }
        systemPrompt += "\n额外JSON字段：coverage=COMPLETE/PARTIAL/NONE（本轮能力是否充分覆盖），nextAbility=下一问实际绑定的能力名称。"
                + "PARTIAL时最多连续追问同项一次，否则优先未覆盖的其他能力；只能从给定清单选择。";
        Map<String, Object> payload = chatJson(systemPrompt, userPrompt, 0.7);
        ReviewFollowupResult result = new ReviewFollowupResult();
        result.setReviewContent(asString(payload.get("reviewContent")));
        result.setReviewType(asString(payload.get("reviewType")));
        result.setCoverage(asString(payload.get("coverage")));
        result.setNextAbility(asString(payload.get("nextAbility")));
        result.setFollowupContent(asString(payload.get("followupContent")));
        result.setTyping(asBoolean(payload.get("typing")));
        // 结束判定归后端（T-12）：模型返回的 isFinished 仅保留不采信
        result.setFinished(false);
        if (isAlgo) {
            result.setNextAlgoStep(asInteger(payload.get("nextAlgoStep")));
        }
        return result;
    }

    public Flux<String> streamRawCompletion(String systemPrompt, String userPrompt, double temperature) {
        AiModelSnapshot snapshot = resolveSnapshot(AiPurpose.INTERVIEW);
        if (snapshot.getApiKey() == null || snapshot.getApiKey().isBlank()) {
            return Flux.error(new BusinessException(500, snapshot.getProviderLabel() + " API Key 未配置"));
        }
        // 流式响应不带 usage，按字符估算兜底（T-19）；取消订阅（用户断开）也要记，否则会漏掉最长的一次调用
        long promptChars = charLength(systemPrompt) + charLength(userPrompt);
        java.util.concurrent.atomic.AtomicLong outputChars = new java.util.concurrent.atomic.AtomicLong();
        java.util.concurrent.atomic.AtomicLong chunkCount = new java.util.concurrent.atomic.AtomicLong();
        Map<String, Object> payload = new HashMap<>();
        payload.put("model", snapshot.getModelId());
        payload.put("temperature", temperature);
        payload.put("stream", true);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));
        return aiModelTransport.streamCompletion(snapshot, payload, Duration.ofSeconds(30))
                .flatMap(this::splitSseLines)
                .filter(line -> !line.isBlank() && !line.startsWith(":"))
                .map(line -> {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("data:")) {
                        trimmed = trimmed.substring("data:".length()).trim();
                    }
                    return trimmed;
                })
                .filter(line -> !line.isBlank())
                .doOnNext(line -> {
                    chunkCount.incrementAndGet();
                    outputChars.addAndGet(extractDeltaChars(line));
                })
                .doFinally(signal -> {
                    // 只记录元数据：不再打印原始 SSE 正文
                    log.debug("AI 流式结束。model={}, chunks={}, outputChars={}, signal={}",
                            snapshot.getModelId(), chunkCount.get(), outputChars.get(), signal);
                    if (snapshot.getPurpose() != null && snapshot.getPurpose().getUsageScope() != null) {
                        aiUsageService.recordEstimated(
                                snapshot.getPurpose().getUsageScope(), promptChars, outputChars.get());
                    }
                });
    }

    /** 流式分片里真正的正文字符数，用于估算 completion token */
    private int extractDeltaChars(String rawLine) {
        if (rawLine == null || rawLine.isBlank() || "[DONE]".equals(rawLine.trim())) {
            return 0;
        }
        try {
            JsonNode root = objectMapper.readTree(rawLine);
            JsonNode choices = root.get("choices");
            if (choices == null || !choices.isArray() || choices.isEmpty()) {
                return 0;
            }
            JsonNode delta = choices.get(0).get("delta");
            if (delta == null) {
                return 0;
            }
            JsonNode content = delta.get("content");
            return content == null || content.isNull() ? 0 : content.asText().length();
        } catch (Exception ex) {
            return 0;
        }
    }

    private long charLength(String value) {
        return value == null ? 0 : value.length();
    }

    /**
     * 训练模式「给点提示」（T-10）：只给方向，不给答案。
     *
     * <p>输出一句 20-50 字的方向性提示，禁止复述问题、禁止给出可直接照抄的结论。</p>
     */
    public String generateHint(String jobTitle, String jdText, String resumeContext,
                               String question, Integer turnNo) {
        String systemPrompt = "你是面试教练，负责在候选人卡住时给一个「方向性提示」。"
                + "\n硬性要求："
                + "\n1) 只输出一句话，20-50 字，中文，不要列表、不要标题、不要 Markdown。"
                + "\n2) 只提示思考方向或结构（例如先给结论再补数据、从哪个维度对比、需要补哪个边界），"
                + "绝不能给出答案本身，也不能替候选人写出结论。"
                + "\n3) 语气简短、平和，像旁白提醒。";
        String userPrompt = "岗位：" + safe(jobTitle)
                + "\n第 " + (turnNo == null ? 1 : turnNo) + " 轮问题：" + safe(question)
                + "\nJD 摘要：" + truncateForPrompt(jdText, 200)
                + "\n简历摘要：" + truncateForPrompt(resumeContext, 200)
                + "\n请给出一句提示。";
        return chat(systemPrompt, userPrompt, 0.5, 1000);
    }

    /**
     * 训练模式「换个角度问」（T-10）：同一考察点换一种问法，不降低难度。
     */
    public String generateRephrase(String jobTitle, String question, Integer turnNo) {
        String systemPrompt = "你是面试官，需要把同一个考察点换一种问法重新提问。"
                + "\n硬性要求："
                + "\n1) 只输出一句问句，25-60 字，中文，不要列表、不要标题、不要 Markdown。"
                + "\n2) 考察点与难度必须与原问题一致，只换切入角度（例如从「怎么做」换成「为什么不那样做」）。"
                + "\n3) 不要解释你在换角度，直接问。";
        String userPrompt = "岗位：" + safe(jobTitle)
                + "\n第 " + (turnNo == null ? 1 : turnNo) + " 轮原问题：" + safe(question)
                + "\n请给出换角度后的问句。";
        return chat(systemPrompt, userPrompt, 0.6);
    }

    static String truncateForPrompt(String text, int max) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            return "无";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    /**
     * 资料预检：一次调用同时产出 brief 与岗位能力覆盖清单（T-11 / D-1 / FR-04）。
     *
     * <p>严禁拆成两次请求——那会让创建会话耗时翻倍，也拿不到「信息缺口 → 澄清问题」的因果关系。
     * 超过 {@code timeoutMs} 时抛异常，由调用方降级（清单置空、走固定轮次）。</p>
     */
    public PrecheckResult generateBriefAndCoverage(String jobTitle, String jdText, String resumeContext,
                                                   String sceneDescribe, long timeoutMs) {
        String systemPrompt = "你是资深技术面试官，正在为一场模拟面试做资料预检。"
                + "\n你必须只输出一个 JSON 对象，不要 Markdown、不要代码块、不要任何额外文字。"
                + "\nJSON 结构固定为："
                + "{\"brief\":{\"summary\":\"候选人画像摘要，1-2句\","
                + "\"requirements\":[\"JD 提炼出的核心要求\"],"
                + "\"highlights\":[\"简历里可验证的亮点\"],"
                + "\"gaps\":[\"影响追问质量的信息缺口\"]},"
                + "\"abilities\":[{\"ability\":\"可验证的核心能力，不超过20字\","
                + "\"expectedEvidence\":\"简历原文片段，没有则空字符串\"}],"
                + "\"questions\":[{\"question\":\"需要用户澄清的问题\","
                + "\"reason\":\"为什么需要这条信息\"}]}"
                + "\n规则："
                + "\n1) brief.summary 用一句话概括候选人画像，必须提到与岗位相关最强的那段经历。"
                + "\n2) requirements 只保留 JD 中真正影响技术选型或考察方式的 2-4 条。"
                + "\n3) highlights 必须是简历里能逐字找到依据的 1-3 条，不允许编造。"
                + "\n4) gaps 只列真正影响面试质量的信息缺口，最多 2 条。"
                + "\n5) abilities 3-5 项，必须可验证，禁止「沟通能力」这类软技能；优先覆盖 JD 反复强调的要求。"
                + "\n6) questions 只在信息缺失时提，最多 2 条，每条都是一句话、能被一句话回答；"
                + "信息完整时必须输出空数组。";
        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("岗位：").append(safe(jobTitle));
        userPrompt.append("\n面试场景：").append(safe(sceneDescribe));
        if (trimToNull(jdText) != null) {
            userPrompt.append("\n\n岗位 JD：\n").append(safe(jdText));
        }
        if (trimToNull(resumeContext) != null) {
            userPrompt.append("\n\n候选人简历：\n").append(safe(resumeContext));
        }
        userPrompt.append("\n\n请输出 JSON。");

        Map<String, Object> payload = chatJson(systemPrompt, userPrompt.toString(), 0.3);
        return parsePrecheckResult(payload);
    }

    private PrecheckResult parsePrecheckResult(Map<String, Object> payload) {
        PrecheckResult result = new PrecheckResult();

        Object briefObj = payload.get("brief");
        if (briefObj instanceof Map<?, ?> briefMap) {
            InterviewBrief brief = new InterviewBrief();
            brief.setSummary(trimToNull(asString(briefMap.get("summary"))));
            brief.setRequirements(parseStringList(briefMap.get("requirements")));
            brief.setHighlights(parseStringList(briefMap.get("highlights")));
            brief.setGaps(parseStringList(briefMap.get("gaps")));
            result.setBrief(brief);
        }

        Object abilitiesObj = payload.get("abilities");
        if (abilitiesObj instanceof List<?> rawAbilities) {
            List<CoveragePlanItem> items = new ArrayList<>();
            for (Object raw : rawAbilities) {
                if (!(raw instanceof Map<?, ?> map)) {
                    continue;
                }
                String ability = trimToNull(asString(map.get("ability")));
                if (ability == null) {
                    continue;
                }
                CoveragePlanItem item = new CoveragePlanItem();
                item.setAbility(ability.length() > 40 ? ability.substring(0, 40) : ability);
                String evidence = trimToNull(asString(map.get("expectedEvidence")));
                item.setExpectedEvidence(evidence == null ? "" : evidence);
                item.setFromResume(evidence != null);
                item.setCovered(null);
                items.add(item);
                if (items.size() >= 5) {
                    break;
                }
            }
            result.setAbilities(items);
        }

        Object questionsObj = payload.get("questions");
        if (questionsObj instanceof List<?> rawQuestions) {
            List<PrecheckQuestion> questions = new ArrayList<>();
            for (Object raw : rawQuestions) {
                if (!(raw instanceof Map<?, ?> map)) {
                    continue;
                }
                String question = trimToNull(asString(map.get("question")));
                if (question == null) {
                    continue;
                }
                questions.add(PrecheckQuestion.of(
                        question.length() > 120 ? question.substring(0, 120) : question,
                        trimToNull(asString(map.get("reason")))));
                if (questions.size() >= 2) {
                    break;
                }
            }
            result.setQuestions(questions);
        }
        return result;
    }

    private List<String> parseStringList(Object raw) {
        List<String> list = new ArrayList<>();
        if (!(raw instanceof List<?> rawList)) {
            return list;
        }
        for (Object item : rawList) {
            String text = trimToNull(asString(item));
            if (text == null) {
                continue;
            }
            list.add(text.length() > 200 ? text.substring(0, 200) : text);
            if (list.size() >= 6) {
                break;
            }
        }
        return list;
    }

    /**
     * 生成反问建议（T-13）：给候选人 2-3 个可直接使用的高质量反问。
     *
     * <p>反问要显出候选人的判断力（问机制、问标准、问风险），不能是查岗式的套话。</p>
     */
    public List<String> generateReverseQuestions(String jobTitle, String jdText, String briefSummary,
                                                 List<String> abilities) {
        List<String> fallback = fallbackReverseQuestions();
        try {
            String systemPrompt = "你是资深技术面试官，正在为刚结束面试的候选人准备反问建议。"
                    + "\n硬性要求："
                    + "\n1) 只输出 JSON：{\"questions\":[\"...\",\"...\",\"...\"]}，不要 Markdown、不要多余文字。"
                    + "\n2) 数量 2-3 条，每条都是一句可以直接问出口的反问，40 字以内。"
                    + "\n3) 反问要显出候选人的判断力：问机制（怎么定的标准）、问风险（踩过什么坑）、"
                    + "问协作（怎么和人对齐）、问成长（这个岗位半年后看什么结果）。"
                    + "\n4) 禁止客套式提问（公司做什么、团队多少人、加班多不多）。"
                    + "\n5) 面向该岗位的具体场景，不要放之四海而皆准。";
            StringBuilder userPrompt = new StringBuilder();
            userPrompt.append("岗位：").append(safe(jobTitle));
            if (trimToNull(briefSummary) != null) {
                userPrompt.append("\n候选人画像：").append(safe(briefSummary));
            }
            if (trimToNull(jdText) != null) {
                userPrompt.append("\n岗位 JD 摘要：").append(truncateForPrompt(jdText, 400));
            }
            if (abilities != null && !abilities.isEmpty()) {
                userPrompt.append("\n本场考察的能力项：").append(String.join("、", abilities));
            }
            userPrompt.append("\n\n请输出 JSON。");

            Map<String, Object> payload = chatJson(systemPrompt, userPrompt.toString(), 0.6,
                    AiPurpose.INTERVIEW_REPORT);
            Object questionsObj = payload.get("questions");
            if (!(questionsObj instanceof List<?> rawList)) {
                return fallback;
            }
            List<String> questions = new ArrayList<>();
            for (Object raw : rawList) {
                String text = trimToNull(asString(raw));
                if (text == null) {
                    continue;
                }
                questions.add(text.length() > 120 ? text.substring(0, 120) : text);
                if (questions.size() >= 3) {
                    break;
                }
            }
            return questions.size() >= 2 ? questions : fallback;
        } catch (Exception ex) {
            log.warn("generateReverseQuestions failed, fallback to template. reason={}", ex.getMessage());
            return fallback;
        }
    }

    /** 反问建议的本地兜底：模型不可用时也要给出可用的卡片 */
    private List<String> fallbackReverseQuestions() {
        return List.of(
                "这个岗位半年后会被用什么标准衡量做得好不好？",
                "团队在技术选型上最容易出现分歧的地方是什么，通常怎么定下来？",
                "如果我入职，前三个月你最希望我先啃下哪一块？");
    }

    /** 模拟面试没有真实公司内部数据，回答严格限定为通用招聘流程与岗位沟通。 */
    public String answerReverseQuestion(String question) {
        String text = question == null ? "" : question;
        if (text.matches("(?s).*(薪|工资|待遇|营收|利润|经营|融资|人数|多少人|未公开|内部数据).*"))
            return "这个我不方便具体说，入职后可以详细了解。";
        if (text.matches("(?s).*(成长|晋升|培养|学习|发展).*"))
            return "我建议入职初期先熟悉业务与交付规范，再逐步承担独立模块，和负责人定期复盘成长目标；具体培养与晋升安排请向招聘方确认。";
        if (text.matches("(?s).*(岗位|职责|目标|标准|前三个月|半年).*"))
            return "这个岗位的工作范围以你提供的岗位说明为依据。可以进一步向招聘方确认前三个月的交付目标、协作边界和评价标准。";
        if (text.matches("(?s).*(团队|协作|技术栈|技术选型|评审).*"))
            return "在模拟场景中，我们关注方案是否经过需求澄清、技术评审与复盘，以及你如何和团队沟通取舍；实际技术栈和组织安排需要由招聘方确认。";
        if (text.matches("(?s).*(流程|面试|后续|通知).*"))
            return "本次模拟面试在反问后生成能力报告与练习建议。真实招聘流程、结果通知时间及后续轮次，请以招聘方正式说明为准。";
        return "本环节可以讨论招聘流程、团队协作、岗位职责和成长路径。你可以从这四个方向选一个具体问题继续准备。";
    }

    public Map<String, Object> generateReverseFeedback(String question) {
        return chatJson("你是面试教练，仅评价候选人反问的具体性、岗位关联和信息价值。"
                + "不回答公司事实，不生成薪酬或内部数据。只输出JSON：{\"quality\":\"good|fair|weak\",\"comment\":\"一句建议\"}。"
                + "这项点评不计入总分。", "候选人反问：" + truncateForPrompt(question, 1000), 0.3,
                AiPurpose.INTERVIEW_REPORT);
    }

    /** 反问评价规则（T-13）：单独成项，不进维度评分 */
    private static final String REVERSE_QA_RULE = "\n反问质量规则（若候选人有反问）："
            + "在 reverseQuality 字段给出 good/fair/weak，在 reverseComment 字段给出 1 句评价"
            + "（例如：问到了技术选型背后的判断标准，属于高质量反问）。"
            + "反问质量不计入 dimensions 的任何维度，也不计入总分，只作为报告里的独立结论。";

    /**
     * 生成单个维度的参考答法（T-15 / FR-11）。
     *
     * <p><b>输入约束是硬性的</b>：只允许维度名、该维度点评、≤2 条证据原文、
     * 岗位与 JD 摘要（各 ≤100 字）。禁止送全量对话与完整简历——
     * 否则单场 token 成本会失控（RK-05）。</p>
     *
     * @param keyPoints 解析出的三要素要点
     */
    public SampleAnswer generateSampleAnswer(String dimensionName, String comment, List<String> evidenceQuotes,
                                              String jobTitle, String jdSummary) {
        String context = buildSampleAnswerContext(dimensionName, comment, evidenceQuotes, jobTitle, jdSummary);
        String systemPrompt = "只输出JSON：{\"keyPoints\":[\"结论\",\"依据\",\"边界\"],\"content\":\"参考表达\"}。"
                + "正文60-120字；依据只用输入事实，不编造数字经历公司信息，不给投资医疗法律结论。";
        context = limitUtf8(context, Math.max(0, 480 - systemPrompt.getBytes(java.nio.charset.StandardCharsets.UTF_8).length));
        Map<String, Object> payload = chatJson(systemPrompt, context, 0.6, AiPurpose.INTERVIEW_REPORT);
        SampleAnswer result = new SampleAnswer();
        result.setKeyPoints(parseStringList(payload.get("keyPoints")));
        result.setContent(asString(payload.get("content")));
        return result;
    }

    /**
     * 参考答法的输入构造（T-15 硬性约束的唯一入口）。
     *
     * <p>单独成方法便于 code review 与 token 统计：任何字段超限都在这里截断，
     * 不给调用方越界的机会。</p>
     */
    static String buildSampleAnswerContext(String dimensionName, String comment, List<String> evidenceQuotes,
                                           String jobTitle, String jdSummary) {
        StringBuilder sb = new StringBuilder();
        sb.append("维度:").append(truncateForPrompt(dimensionName, 8));
        sb.append("\n点评:").append(truncateForPrompt(comment, 8));
        sb.append("\n岗位:").append(truncateForPrompt(jobTitle, 8));
        sb.append("\nJD:").append(truncateForPrompt(jdSummary, 8));
        sb.append("\n原话:");
        if (evidenceQuotes != null) evidenceQuotes.stream().filter(q -> q != null && !q.isBlank()).limit(2)
                .forEach(q -> sb.append(truncateForPrompt(q, 24)).append("/"));
        return sb.toString();
    }

    private static String limitUtf8(String text, int maxBytes) {
        StringBuilder result = new StringBuilder();
        int bytes = 0;
        for (int offset = 0; offset < text.length();) {
            int point = text.codePointAt(offset);
            String next = new String(Character.toChars(point));
            int size = next.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (bytes + size > maxBytes) break;
            result.append(next);
            bytes += size;
            offset += Character.charCount(point);
        }
        return result.toString();
    }

    /** 参考答法生成结果 */
    @Data
    public static class SampleAnswer {

        private List<String> keyPoints = new ArrayList<>();

        private String content;
    }

    private String chat(String systemPrompt, String userPrompt, double temperature) {
        return chat(systemPrompt, userPrompt, temperature, resolveTimeoutMs(), AiPurpose.INTERVIEW);
    }

    /**
     * 带独立超时的模型调用：预检要求 8 秒内返回（NFR-01），不能复用全局 120 秒超时。
     */
    private String chat(String systemPrompt, String userPrompt, double temperature, long timeoutMs) {
        return chat(systemPrompt, userPrompt, temperature, timeoutMs, AiPurpose.INTERVIEW);
    }

    /**
     * @param purpose 业务用途（M07-AI-01）。显式传入，不按 usage scope 反推——
     *                报告也计入面试统计，按 scope 猜会把报告打到对话渠道。
     */
    private String chat(String systemPrompt, String userPrompt, double temperature, long timeoutMs,
                        AiPurpose purpose) {
        return chat(systemPrompt, userPrompt, temperature, timeoutMs, purpose, resolveSnapshot(purpose));
    }

    /**
     * 使用已解析的不可变快照执行一次逻辑调用：同一次逻辑调用内的 JSON 重试
     * 必须复用同一快照，不能中途重新解析配置导致两次请求打到不同渠道/Key。
     */
    private String chat(String systemPrompt, String userPrompt, double temperature, long timeoutMs,
                        AiPurpose purpose, AiModelSnapshot snapshot) {
        if (snapshot.getApiKey() == null || snapshot.getApiKey().isBlank()) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " API Key 未配置");
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("model", snapshot.getModelId());
        payload.put("temperature", temperature);
        boolean resumeRequest = AiPurpose.RESUME == purpose;
        // 简历用途的输出预算固定 32768，不因换渠道或通过探测而降低
        payload.put("max_tokens", resumeRequest ? 32768 : 8192);
        if (resumeRequest) {
            payload.put("response_format", Map.of("type", "json_object"));
        }
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));
        long startedNanos = System.nanoTime();
        Map<String, Object> response = executeChatRequest(payload, timeoutMs, snapshot);
        if (response == null) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 响应为空");
        }
        recordUsage(response, purpose);
        Object choicesObj = response.get("choices");
        if (!(choicesObj instanceof List<?> choices) || choices.isEmpty()) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 响应格式错误");
        }
        Object firstObj = choices.get(0);
        if (!(firstObj instanceof Map<?, ?> firstChoice)) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 响应格式错误");
        }
        Object messageObj = firstChoice.get("message");
        if (!(messageObj instanceof Map<?, ?> message)) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 响应格式错误");
        }
        Object contentObj = message.get("content");
        String content = (contentObj != null && !contentObj.toString().isBlank())
                ? contentObj.toString().trim() : null;
        Object rawReason = firstChoice.get("finish_reason");
        String rawFinishReason = rawReason == null ? null : rawReason.toString().trim();
        boolean abnormalFinish = rawFinishReason != null && !rawFinishReason.isEmpty()
                && !"stop".equalsIgnoreCase(rawFinishReason);
        if (resumeRequest) {
            String reason = rawFinishReason == null ? "unknown" : rawFinishReason.toLowerCase(Locale.ROOT);
            if (!List.of("stop", "length", "content_filter", "unknown").contains(reason)) {
                reason = "other";
            }
            log.info("Resume model response: finishReason={}, contentChars={}, durationMs={}, model={}",
                    reason, content == null ? 0 : content.length(),
                    (System.nanoTime() - startedNanos) / 1_000_000L, snapshot.getModelId());
            if ("length".equals(reason)) {
                throw new BusinessException(500, "简历分析内容过长，生成结果被截断，请精简简历或岗位描述后重试");
            }
        }
        // RRR-01：与探测标准一致，非 stop 的异常结束（length/content_filter 等）不当作成功
        if (abnormalFinish) {
            String safeReason = switch (rawFinishReason.toLowerCase(Locale.ROOT)) {
                case "length" -> "length";
                case "content_filter" -> "content_filter";
                case "tool_calls" -> "tool_calls";
                default -> "other";
            };
            log.warn("AI chat finished abnormally. purpose={}, finishReason={}, model={}",
                    purpose, safeReason, snapshot.getModelId());
            throw new BusinessException(500, snapshot.getProviderLabel()
                    + " 返回异常结束（finish_reason=" + safeReason + "）");
        }
        // Never fall back to reasoning_content — it is the model's internal
        // chain-of-thought and must not leak into interview-facing responses.
        if (content == null) {
            throw new BusinessException(500, snapshot.getProviderLabel() + " 返回内容为空");
        }
        return content.trim();
    }

    private Map<String, Object> executeChatRequest(Map<String, Object> payload, long timeoutMs,
                                                   AiModelSnapshot snapshot) {
        long effectiveTimeout = timeoutMs > 0 ? timeoutMs : resolveTimeoutMs();
        try {
            return aiModelTransport.chatCompletion(snapshot, payload, effectiveTimeout);
        } catch (AiUpstreamException ex) {
            String message = AiUpstreamException.TIMEOUT.equals(ex.getErrorCode())
                    ? snapshot.getProviderLabel() + " 请求超时"
                    : snapshot.getProviderLabel() + " 请求失败：" + ex.getMessage();
            throw new BusinessException(500, message);
        } catch (Exception ex) {
            log.warn("AI 请求异常。model={}, errorClass={}", snapshot.getModelId(), ex.getClass().getName());
            throw new BusinessException(500, defaultErrorMessage(ex, snapshot.getProviderLabel()));
        }
    }

    private long resolveTimeoutMs() {
        if (deepSeekRequestTimeoutMs < 1000) {
            return 1000L;
        }
        return deepSeekRequestTimeoutMs;
    }

    /**
     * 解析本次调用的不可变快照：后台未绑定或开关关闭时回落到环境配置。
     */
    private AiModelSnapshot resolveSnapshot(AiPurpose purpose) {
        LegacyAiEndpoint legacy = new LegacyAiEndpoint("DeepSeek", deepSeekBaseUrl, deepSeekApiKey, deepSeekModel,
                resolveTimeoutMs(), Math.max(0, deepSeekRequestRetry), Boolean.TRUE, Boolean.FALSE, 8192);
        if (aiModelConfigResolver == null) {
            return AiModelSnapshot.legacy(purpose, legacy);
        }
        AiModelSnapshot snapshot = aiModelConfigResolver.resolve(purpose, legacy);
        return snapshot == null ? AiModelSnapshot.legacy(purpose, legacy) : snapshot;
    }

    /**
     * 从响应里取 usage 记账（T-19）。缺字段或格式异常一律忽略——
     * 统计是旁路，绝不能因为模型少返一个字段就让面试报错。
     */
    private void recordUsage(Map<String, Object> response, AiPurpose purpose) {
        String scope = purpose.getUsageScope();
        if (scope == null) {
            return;
        }
        try {
            Object usageObj = response.get("usage");
            if (!(usageObj instanceof Map<?, ?> usage)) {
                return;
            }
            aiUsageService.record(scope, asLong(usage.get("prompt_tokens")), asLong(usage.get("completion_tokens")));
        } catch (Exception ex) {
            log.debug("Failed to read AI usage. scope={}, reason={}", scope, ex.getMessage());
        }
    }

    private long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private String defaultErrorMessage(Exception ex, String label) {
        String text = ex.getMessage();
        String prefix = label == null || label.isBlank() ? "AI" : label;
        if (text == null || text.isBlank()) {
            return prefix + " 请求失败";
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("timeout")) {
            return prefix + " 请求超时";
        }
        return prefix + " 请求失败：" + text;
    }

    /**
     * 解析模型返回的 JSON。
     *
     * <p>模型偶发多带解释文字、代码围栏、全角引号或尾随逗号，这里逐级清洗后再解析，
     * 避免一次格式抖动就让整场面试的点评或评估直接失败。</p>
     */
    private Map<String, Object> parseJsonContent(String content) {
        if (content == null || content.isBlank()) {
            throw new BusinessException(500, "DeepSeek 返回内容为空");
        }
        try {
            return objectMapper.readValue(content, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ignored) {
        }
        String block = extractFirstJsonBlock(content);
        if (block != null) {
            try {
                return objectMapper.readValue(block, new TypeReference<Map<String, Object>>() {});
            } catch (Exception ignored) {
            }
            String cleaned = sanitizeJson(block);
            try {
                return objectMapper.readValue(cleaned, new TypeReference<Map<String, Object>>() {});
            } catch (Exception ignored) {
            }
        }
        throw new BusinessException(500, "DeepSeek 返回 JSON 解析失败");
    }

    /** 取出第一个括号平衡的 JSON 对象块（避免尾部散文里的花括号干扰） */
    private String extractFirstJsonBlock(String content) {
        int start = content.indexOf('{');
        if (start < 0) {
            return null;
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < content.length(); i++) {
            char c = content.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return content.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    /** 清洗常见格式问题：围栏、全角引号、尾随逗号、控制字符 */
    private String sanitizeJson(String json) {
        String cleaned = json.replaceAll("(?s)```[a-zA-Z]*", " ").replace("```", " ")
                .replace((char) 0x201C, '"').replace((char) 0x201D, '"')
                .replace((char) 0x2018, '"').replace((char) 0x2019, '"')
                .replaceAll(",\\s*([}\\]])", "$1")
                .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "");
        return cleaned.trim();
    }

    /**
     * 带一次重试的 JSON 调用：模型偶发 JSON 格式抖动时重试一次，
     * 避免整场面试的点评、清单或评估直接失败。
     */
    private Map<String, Object> chatJson(String systemPrompt, String userPrompt, double temperature) {
        return chatJson(systemPrompt, userPrompt, temperature, AiPurpose.INTERVIEW);
    }

    private Map<String, Object> chatJson(String systemPrompt, String userPrompt, double temperature,
                                         AiPurpose purpose) {
        Exception lastError = null;
        // 一次逻辑调用只解析一次配置：JSON 重试复用同一快照（同一渠道/Key/模型/超时）
        AiModelSnapshot snapshot = resolveSnapshot(purpose);
        long timeoutMs = resolveTimeoutMs();
        for (int attempt = 0; attempt < 2; attempt++) {
            String system = attempt == 0
                    ? systemPrompt
                    : systemPrompt + "\n再次强调：只输出一个合法的 JSON 对象，不要任何解释文字、不要代码围栏。";
            String content = chat(system, userPrompt, attempt == 0 ? temperature : Math.max(0.1, temperature - 0.2),
                    timeoutMs, purpose, snapshot);
            try {
                Map<String, Object> parsed = parseJsonContent(content);
                if (parsed == null || (AiPurpose.RESUME == purpose && parsed.isEmpty())) {
                    throw new BusinessException(500, "AI 返回 JSON 解析失败");
                }
                return parsed;
            } catch (Exception ex) {
                lastError = ex;
                log.warn("AI JSON parse failed, attempt={}, reason={}", attempt + 1, ex.getMessage());
            }
        }
        if (lastError instanceof BusinessException businessException) {
            throw businessException;
        }
        throw new BusinessException(500, "DeepSeek 返回 JSON 解析失败");
    }

    private String safe(String value) {
        if (value == null || value.isBlank()) {
            return "无";
        }
        return value;
    }

    private String asString(Object value) {
        return value == null ? null : value.toString();
    }

    private Boolean asBoolean(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        String text = value.toString();
        if ("true".equalsIgnoreCase(text) || "1".equals(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text) || "0".equals(text)) {
            return false;
        }
        return null;
    }

    private Integer asInteger(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private List<String> fallbackAlgorithmFlowSteps(String algorithmDirection) {
        String topic = safe(algorithmDirection);
        String normalized = "无".equals(topic) ? "算法基础" : topic;
        List<String> steps = new ArrayList<>();
        steps.add("请先描述" + normalized + "题目的朴素思路并说明适用场景");
        steps.add("请给出" + normalized + "的优化方案与关键剪枝/数据结构选择");
        steps.add("请分析该方案的时间复杂度与空间复杂度并说明瓶颈");
        steps.add("请补充边界输入、异常情况与可验证的测试用例");
        steps.add("请将该思路迁移到同类变式题并说明泛化方法");
        return steps;
    }

    /**
     * 生成岗位能力覆盖计划（IM-08）。
     *
     * <p>从 JD 抽取 3-5 项核心能力，并附上简历中已有的支撑证据。
     * 失败或没有可用输入时返回空列表，调用方按「无覆盖清单」降级，
     * 不阻塞面试创建。</p>
     */
    public List<CoveragePlanItem> generateCoveragePlan(String jobTitle, String jdText, String resumeContext) {
        String jd = trimToNull(jdText);
        String resume = trimToNull(resumeContext);
        if (jd == null && resume == null) {
            return new ArrayList<>();
        }
        try {
            String systemPrompt = "你是资深技术面试官。请根据岗位 JD 与候选人简历，列出这场面试必须覆盖的 3-5 项核心能力。\n"
                    + "规则：\n"
                    + "1) 能力必须是可验证的技术或业务能力，用具体对象描述，不超过20字，例如「高并发下单链路的压测与优化」；\n"
                    + "2) 禁止输出「沟通能力」「学习能力」这类无法验证的软技能；\n"
                    + "3) 每项给出简历中的支撑证据，必须逐字摘抄简历原文，简历没有相关内容时输出空字符串；\n"
                    + "4) 优先覆盖 JD 中反复强调的要求；没有 JD 时从简历项目反推最能体现水平的3-5项。\n"
                    + "只输出 JSON，不要 Markdown：{\"abilities\":[{\"ability\":\"...\",\"expectedEvidence\":\"简历原文片段或空字符串\"}]}";
            StringBuilder userPrompt = new StringBuilder();
            userPrompt.append("岗位：").append(safe(jobTitle));
            if (jd != null) {
                userPrompt.append("\n\n岗位 JD：\n").append(safe(jd));
            }
            if (resume != null) {
                userPrompt.append("\n\n候选人简历：\n").append(safe(resume));
            }
            userPrompt.append("\n\n请输出 JSON。");
            String content = chat(systemPrompt, userPrompt.toString(), 0.3);
            Map<String, Object> payload = parseJsonContent(content);
            Object abilitiesObj = payload.get("abilities");
            List<CoveragePlanItem> items = new ArrayList<>();
            if (abilitiesObj instanceof List<?> rawList) {
                for (Object item : rawList) {
                    if (!(item instanceof Map<?, ?> map)) {
                        continue;
                    }
                    String ability = trimToNull(asString(map.get("ability")));
                    if (ability == null) {
                        continue;
                    }
                    CoveragePlanItem plan = new CoveragePlanItem();
                    plan.setAbility(ability.length() > 40 ? ability.substring(0, 40) : ability);
                    String evidence = trimToNull(asString(map.get("expectedEvidence")));
                    plan.setExpectedEvidence(evidence == null ? "" : evidence);
                    plan.setFromResume(evidence != null);
                    plan.setCovered(null);
                    items.add(plan);
                    if (items.size() >= 5) {
                        break;
                    }
                }
            }
            return items;
        } catch (Exception ex) {
            log.warn("generateCoveragePlan failed, fallback to empty plan. reason={}", ex.getMessage());
            return new ArrayList<>();
        }
    }

    public EvaluateInterviewResponse evaluateInterview(String mode, String conversationText, String jobTitle,
                                                       String resumeContext) {
        return evaluateInterview(mode, conversationText, jobTitle, resumeContext, null);
    }

    /**
     * 带岗位能力覆盖清单的评估（IM-08）：清单非空时，要求模型逐项判断本场是否覆盖到。
     *
     * <p>T-13 起额外评估候选人的反问质量；反问单独成项，<b>不计入维度评分与总分</b>。</p>
     */
    public EvaluateInterviewResponse evaluateInterview(String mode, String conversationText, String jobTitle,
                                                       String resumeContext, List<CoveragePlanItem> coveragePlan,
                                                       String reverseQuestion) {
        return evaluateInterviewInternal(mode, conversationText, jobTitle, resumeContext, coveragePlan, reverseQuestion);
    }

    /**
     * 带岗位能力覆盖清单的评估（IM-08）：清单非空时，要求模型逐项判断本场是否覆盖到。
     */
    public EvaluateInterviewResponse evaluateInterview(String mode, String conversationText, String jobTitle,
                                                       String resumeContext,
                                                       List<CoveragePlanItem> coveragePlan) {
        return evaluateInterviewInternal(mode, conversationText, jobTitle, resumeContext, coveragePlan, null);
    }

    private EvaluateInterviewResponse evaluateInterviewInternal(String mode, String conversationText, String jobTitle,
                                                       String resumeContext,
                                                       List<CoveragePlanItem> coveragePlan,
                                                       String reverseQuestion) {
        boolean isAlgo = "ALGORITHM".equalsIgnoreCase(mode);
        String systemPrompt;
        String userPrompt;

        if (isAlgo) {
            systemPrompt = "你是大厂算法面试官，刚刚完成了一场算法专项模拟面试。"
                    + "请基于完整的面试对话记录，对候选人进行综合评分。"
                    + "核心规则：你必须以第一人称直接对候选人说话。严禁输出思考过程或第三方描述。"
                    + "评分维度（每项0-20分，总分0-100）：\n"
                    + "1) 算法正确性 — 解题思路是否正确，关键步骤是否清晰\n"
                    + "2) 复杂度分析 — 时间/空间复杂度分析是否准确、完整\n"
                    + "3) 边界处理 — 是否考虑边界case、异常输入、鲁棒性\n"
                    + "4) 代码思维 — 是否具备工程化的代码表达能力\n"
                    + "5) 综合印象 — 沟通逻辑、问题拆解能力、抗压表现\n"
                    + "评分标准：0-5=完全未涉及，6-10=有提及但浅，11-15=基本到位，16-20=优秀。\n"
                    + "证据锚点规则（必做）：每个维度必须给出1-2条证据，格式为 {\"turnNo\":轮次整数,\"quote\":\"从候选人原话中逐字摘录的片段，不超过40字\"}；引用必须来自候选人的回答原文，不得改写润色；如果该维度在对话中找不到任何支撑证据，把 evidenceInsufficient 设为 true 且 score 设为 null，不要凭印象给分。\n"
                    + "resumeAdvice规则：如果用户提供了简历上下文，请根据面试中暴露的弱点，"
                    + "倒推简历上哪些项目经历或技能描述可以优化，给出1-2条具体的简历改写建议"
                    + "（例如：某个项目的技术深度描述不够、缺少量化成果、关键技能未突出等）。"
                    + "如果用户没有提供简历上下文，resumeAdvice字段输出空字符串\"\"。\n"
                    + "你必须严格输出 JSON，不要 Markdown、不要代码块、不要任何额外文本：\n"
                    + "{\"totalScore\":85,\"summary\":\"...\",\"dimensions\":[{\"name\":\"算法正确性\",\"score\":17,\"maxScore\":20,\"comment\":\"...\",\"evidence\":[{\"turnNo\":2,\"quote\":\"候选人原话片段\"}],\"evidenceInsufficient\":false},...],\"highlights\":\"...\",\"improvements\":\"...\",\"suggestion\":\"...\",\"resumeAdvice\":\"...\"}\n"
                    + "要求：summary直接对候选人说话2-3句；每个dimension的comment是1-2句点评；highlights总结1-2个亮点；improvements指出1-2个改进方向；suggestion给出1条具体可行的学习建议；resumeAdvice直接对候选人说话1-2句简历优化建议。";
            userPrompt = "岗位：" + safe(jobTitle)
                    + "\n模式：算法专项面试\n"
                    + "\n面试对话记录：\n" + safe(conversationText)
                    + (resumeContext != null && !resumeContext.isBlank()
                            ? "\n\n候选人简历上下文：\n" + safe(resumeContext)
                            : "")
                    + "\n请严格按照指定JSON格式输出评分结果。";
        } else {
            systemPrompt = "你是大厂技术面试官，刚刚完成了一场综合能力模拟面试。"
                    + "请基于完整的面试对话记录，对候选人进行综合评分。"
                    + "核心规则：你必须以第一人称直接对候选人说话。严禁输出思考过程或第三方描述。"
                    + "评分维度（每项0-20分，总分0-100）：\n"
                    + "1) 岗位匹配度 — 项目经验与岗位JD的匹配程度\n"
                    + "2) 项目经验 — 项目复杂度、候选人角色与技术决策能力\n"
                    + "3) 技术深度 — 对技术原理的理解深度与横向对比能力\n"
                    + "4) 沟通表达 — 结构化表达能力，结论先行的习惯\n"
                    + "5) 综合印象 — 整体技术视野、学习潜力、抗压表现\n"
                    + "评分标准：0-5=完全未涉及，6-10=有提及但浅，11-15=基本到位，16-20=优秀。\n"
                    + "证据锚点规则（必做）：每个维度必须给出1-2条证据，格式为 {\"turnNo\":轮次整数,\"quote\":\"从候选人原话中逐字摘录的片段，不超过40字\"}；引用必须来自候选人的回答原文，不得改写润色；如果该维度在对话中找不到任何支撑证据，把 evidenceInsufficient 设为 true 且 score 设为 null，不要凭印象给分。\n"
                    + "resumeAdvice规则：如果用户提供了简历上下文，请根据面试中暴露的弱点，"
                    + "倒推简历上哪些项目经历或技能描述可以优化，给出1-2条具体的简历改写建议"
                    + "（例如：某个项目的技术深度描述不够、缺少量化成果、关键技能未突出等）。"
                    + "如果用户没有提供简历上下文，resumeAdvice字段输出空字符串\"\"。\n"
                    + "你必须严格输出 JSON，不要 Markdown、不要代码块、不要任何额外文本：\n"
                    + "{\"totalScore\":85,\"summary\":\"...\",\"dimensions\":[{\"name\":\"岗位匹配度\",\"score\":17,\"maxScore\":20,\"comment\":\"...\",\"evidence\":[{\"turnNo\":2,\"quote\":\"候选人原话片段\"}],\"evidenceInsufficient\":false},...],\"highlights\":\"...\",\"improvements\":\"...\",\"suggestion\":\"...\",\"resumeAdvice\":\"...\"}\n"
                    + "要求：summary直接对候选人说话2-3句；每个dimension的comment是1-2句点评；highlights总结1-2个亮点；improvements指出1-2个改进方向；suggestion给出1条具体可行的学习建议；resumeAdvice直接对候选人说话1-2句简历优化建议。";
            userPrompt = "岗位：" + safe(jobTitle)
                    + "\n模式：综合能力面试\n"
                    + "\n面试对话记录：\n" + safe(conversationText)
                    + (resumeContext != null && !resumeContext.isBlank()
                            ? "\n\n候选人简历上下文：\n" + safe(resumeContext)
                            : "")
                    + "\n请严格按照指定JSON格式输出评分结果。";
        }
        if (coveragePlan != null && !coveragePlan.isEmpty()) {
            systemPrompt = systemPrompt + COVERAGE_RULE;
            userPrompt = userPrompt + buildCoveragePrompt(coveragePlan);
        }
        // T-13：候选人的反问单独评价，不计入维度评分与总分
        if (reverseQuestion != null && !reverseQuestion.isBlank()) {
            systemPrompt = systemPrompt + REVERSE_QA_RULE;
            userPrompt = userPrompt + "\n\n候选人最后的反问：" + safe(reverseQuestion);
        }
        Map<String, Object> payload = chatJson(systemPrompt, userPrompt, 0.5, AiPurpose.INTERVIEW_REPORT);
        EvaluateInterviewResponse response = new EvaluateInterviewResponse();
        response.setTotalScore(asInteger(payload.get("totalScore")));
        response.setSummary(asString(payload.get("summary")));
        response.setHighlights(asString(payload.get("highlights")));
        response.setImprovements(asString(payload.get("improvements")));
        response.setSuggestion(asString(payload.get("suggestion")));
        if (reverseQuestion != null && !reverseQuestion.isBlank()) {
            EvaluateInterviewResponse.ReverseQuestion reverse = new EvaluateInterviewResponse.ReverseQuestion();
            reverse.setQuestion(reverseQuestion);
            reverse.setQuality(asString(payload.get("reverseQuality")));
            reverse.setComment(asString(payload.get("reverseComment")));
            response.setReverseQuestion(reverse);
        }
        response.setResumeAdvice(asString(payload.get("resumeAdvice")));

        Object dimsObj = payload.get("dimensions");
        List<EvaluateInterviewResponse.DimensionScore> dimensions = new ArrayList<>();
        if (dimsObj instanceof List<?> rawList) {
            for (Object item : rawList) {
                if (item instanceof Map<?, ?> dim) {
                    EvaluateInterviewResponse.DimensionScore ds = new EvaluateInterviewResponse.DimensionScore();
                    ds.setName(asString(dim.get("name")));
                    ds.setScore(asInteger(dim.get("score")));
                    ds.setMaxScore(asInteger(dim.get("maxScore")));
                    ds.setComment(asString(dim.get("comment")));
                    ds.setEvidence(parseEvidence(dim.get("evidence")));
                    boolean insufficient = Boolean.TRUE.equals(dim.get("evidenceInsufficient"))
                            || (ds.getEvidence().isEmpty() && ds.getScore() == null);
                    ds.setEvidenceInsufficient(insufficient);
                    // 证据不足时不允许给分：宁可不打分，也不要一个无从追溯的印象分（IM-09）
                    if (insufficient) {
                        ds.setScore(null);
                    }
                    dimensions.add(ds);
                }
            }
        }
        response.setDimensions(dimensions);
        response.setCoveragePlan(mergeCoverage(coveragePlan, payload.get("coverage")));
        response.setCoverageRate(computeCoverageRate(response.getCoveragePlan()));

        // RRR-01：新生成报告必须先通过最小业务契约校验，再返回给持久化层
        String rawContractError;
        try {
            EvaluateInterviewResponse rawDto = objectMapper.convertValue(payload, EvaluateInterviewResponse.class);
            rawContractError = AiBusinessResultValidator.reportError(rawDto);
        } catch (IllegalArgumentException ex) {
            rawContractError = "报告字段类型不符合业务 DTO";
        }
        String contractError = rawContractError != null
                ? rawContractError : AiBusinessResultValidator.reportError(response);
        if (contractError != null) {
            log.warn("Report result failed contract validation. error={}", contractError);
            throw new BusinessException(500, "AI 报告结果不完整，请重试（" + contractError + "）");
        }
        return response;
    }

    /** 覆盖判定的附加约束，仅在提供清单时拼进 system prompt */
    private static final String COVERAGE_RULE = "\n覆盖判定规则（必做）：用户会给出本场面试应覆盖的能力清单，"
            + "请逐项判断本场对话是否覆盖到：covered 为 true/false；turnNo 为覆盖到该能力的轮次（未覆盖填 null）；"
            + "performance 为一句话表现小结（未覆盖填空字符串）；最后给出 coverageRate（已覆盖项 / 总项 × 100 的整数）。\n"
            + "输出 JSON 时在顶层追加：\"coverage\":[{\"ability\":\"原文照抄清单里的能力名\",\"covered\":true,\"turnNo\":2,\"performance\":\"...\"}],\"coverageRate\":60\n";

    private String buildCoveragePrompt(List<CoveragePlanItem> plan) {
        StringBuilder builder = new StringBuilder("\n\n本场面试应覆盖的能力清单（逐项判定）：");
        for (int i = 0; i < plan.size(); i++) {
            builder.append("\n").append(i + 1).append(". ").append(safe(plan.get(i).getAbility()));
            String evidence = plan.get(i).getExpectedEvidence();
            if (evidence != null && !evidence.isBlank()) {
                builder.append("（简历证据：").append(safe(evidence)).append("）");
            }
        }
        return builder.toString();
    }

    /**
     * 把模型返回的覆盖判定合并回原清单：
     * 以清单顺序为基准，模型少给或改措辞都不会让清单项消失，无法判定的一律视为未覆盖。
     */
    List<CoveragePlanItem> mergeCoverage(List<CoveragePlanItem> plan, Object rawCoverage) {
        if (plan == null || plan.isEmpty()) {
            return new ArrayList<>();
        }
        List<CoveragePlanItem> merged = new ArrayList<>();
        List<Map<?, ?>> verdicts = new ArrayList<>();
        if (rawCoverage instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    verdicts.add(map);
                }
            }
        }
        for (int i = 0; i < plan.size(); i++) {
            CoveragePlanItem source = plan.get(i);
            CoveragePlanItem target = new CoveragePlanItem();
            target.setAbility(source.getAbility());
            target.setExpectedEvidence(source.getExpectedEvidence());
            target.setFromResume(source.getFromResume());
            Map<?, ?> verdict = null;
            String ability = trimToNull(source.getAbility());
            for (Map<?, ?> candidate : verdicts) {
                String name = trimToNull(asString(candidate.get("ability")));
                if (name != null && ability != null && name.equals(ability)) {
                    verdict = candidate;
                    break;
                }
            }
            if (verdict == null && i < verdicts.size()) {
                verdict = verdicts.get(i);
            }
            if (verdict != null) {
                target.setCovered(Boolean.TRUE.equals(verdict.get("covered")));
                target.setTurnNo(asInteger(verdict.get("turnNo")));
                String performance = trimToNull(asString(verdict.get("performance")));
                target.setPerformance(performance == null ? "" : performance);
            } else {
                target.setCovered(false);
                target.setPerformance("");
            }
            merged.add(target);
        }
        return merged;
    }

    Integer computeCoverageRate(List<CoveragePlanItem> plan) {
        if (plan == null || plan.isEmpty()) {
            return null;
        }
        int covered = 0;
        for (CoveragePlanItem item : plan) {
            if (Boolean.TRUE.equals(item.getCovered())) {
                covered++;
            }
        }
        return Math.round(covered * 100f / plan.size());
    }

    /**
     * 解析维度的证据锚点（IM-09）。模型给出的轮次非法或引文为空时逐条丢弃，
     * 不做兜底补全——宁可显示「证据不足」，也不要伪造一条引用。
     */
    List<EvaluateInterviewResponse.EvidenceItem> parseEvidence(Object raw) {
        List<EvaluateInterviewResponse.EvidenceItem> items = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return items;
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            Integer turnNo = asInteger(map.get("turnNo"));
            String quote = trimToNull(asString(map.get("quote")));
            if (turnNo == null || turnNo < 1 || quote == null) {
                continue;
            }
            EvaluateInterviewResponse.EvidenceItem evidence = new EvaluateInterviewResponse.EvidenceItem();
            evidence.setTurnNo(turnNo);
            evidence.setQuote(quote.length() > 120 ? quote.substring(0, 120) : quote);
            items.add(evidence);
            if (items.size() >= 2) {
                break;
            }
        }
        return items;
    }

    /**
     * 逐轮评价标签分类：输入本轮回答 + 本轮点评正文，输出 POSITIVE / NEUTRAL / IMPROVE。
     * 任一步失败返回 null（表示本轮未评定），调用方不得用默认值兜底。
     */
    public String classifyReviewType(String answerContent, String reviewContent) {
        String answer = trimToNull(answerContent);
        String review = trimToNull(reviewContent);
        if (answer == null) {
            return null;
        }
        try {
            AiModelSnapshot snapshot = resolveSnapshot(AiPurpose.INTERVIEW_REPORT);
            if (snapshot.getApiKey() == null || snapshot.getApiKey().isBlank()) {
                return null;
            }
            String systemPrompt = "你是严格的技术面试评审助手。任务：根据候选人的本轮回答和面试官的点评正文，"
                    + "判定本轮回答的质量等级。判定必须依据语义与证据，不得依据字数、格式或是否分点。\n"
                    + "等级定义：\n"
                    + "POSITIVE — 概念正确、结构完整，含量化结果或可验证细节，无关键错误；\n"
                    + "NEUTRAL — 方向基本正确但缺少细节、量化或深度，或表述零散；\n"
                    + "IMPROVE — 存在关键概念错误、答非所问、内容明显不足。\n"
                    + "约束：若点评正文指出了关键概念错误，则不得判为 POSITIVE。\n"
                    + "只输出如下 JSON，不要 Markdown、不要解释：{\"reviewType\":\"POSITIVE\"}";
            String userPrompt = "候选人本轮回答：\n" + trimToLength(answer, 2000)
                    + "\n\n面试官点评正文：\n" + trimToLength(review == null ? "（无）" : review, 2000);
            String content = chat(systemPrompt, userPrompt, 0.0, resolveTimeoutMs(),
                    AiPurpose.INTERVIEW_REPORT, snapshot);
            Map<String, Object> json = parseJsonContent(content);
            String raw = asString(json.get("reviewType"));
            if (raw == null) {
                return null;
            }
            String normalized = raw.trim().toUpperCase(Locale.ROOT);
            if ("POSITIVE".equals(normalized) || "NEUTRAL".equals(normalized) || "IMPROVE".equals(normalized)) {
                return normalized;
            }
            return null;
        } catch (Exception ex) {
            log.warn("classifyReviewType failed, treat as unevaluated. reason={}", ex.getMessage());
            return null;
        }
    }

    static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String trimToLength(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    public ResumeOptimizeResponse optimizeResume(String resumeText, String jobDescription,
                                                  List<String> interviewInsights) {
        String systemPrompt = "你是资深技术招聘专家和简历优化顾问。"
                + "请仔细分析以下简历，给出专业的优化建议。"
                + "核心规则：你必须以第一人称直接对求职者说话，语气专业、具体、有建设性。严禁输出思考过程或第三方描述。"
                + "评分维度（每项0-25分，总分0-100）：\n"
                + "1) 完整性 — 是否包含教育背景、技能、项目经历、工作经历等关键模块\n"
                + "2) 关键词匹配 — 是否使用了行业术语和岗位相关技术关键词\n"
                + "3) 结构清晰度 — 布局是否逻辑清晰、层次分明、易于快速扫描\n"
                + "4) 表达量化度 — 成就是否有数据支撑、描述是否简洁有力、使用行动导向语言\n"
                + "评分标准：0-6=严重缺失，7-12=有待加强，13-18=基本合格，19-25=优秀。\n"
                + "sectionAdvice规则：将简历按实际段落/模块拆分，"
                + "对每个模块给出：\n"
                + "  · originalSummary：用1句话概括该模块当前写了什么；\n"
                + "  · originalText：原封不动摘录该模块在简历中的原文（保留换行，不要概括、不要改写）；\n"
                + "  · rewrittenText：改写后的完整段落文本，可直接替换原文用于投递；"
                + "只能重组、精简、强化表达，严禁编造原文不存在的数字、公司、技术、成果或时间；"
                + "如果原文本模块没有任何量化结果，改写稿不得出现任何百分比或数字，"
                + "改为在段落末尾写「【待补充：建议填写 <具体指标名>】」，由用户自行填写真实数据；\n"
                + "  · suggestion：1-2句说明这次改写做了什么调整。\n"
                + "覆盖3-6个主要模块即可，不要过度拆分。\n"
                + "jdMatch规则：如果用户提供了JD，分析简历与JD的匹配程度（200字以内），"
                + "指出匹配良好的点和需要加强的点。如果没有JD，输出空字符串\"\"。\n"
                + "jdRequirements规则：如果用户提供了JD，把JD拆成3-6条硬性要求逐条对照简历判定：\n"
                + "  · requirement：JD 中的原始要求，40字以内；\n"
                + "  · evidence：简历中支撑该要求的原文片段（照抄，不要概括）；没有支撑时输出空字符串；\n"
                + "  · status：只能是「已具备」「表达不足」「缺失」三者之一；\n"
                + "  · action：下一步要做的具体动作，40字以内。\n"
                + "如果没有提供JD，输出空数组[]。\n"
                + "interviewInsights规则：如果提供了面试历史洞察，"
                + "结合面试中暴露的弱点，反向推导简历上哪些地方需要优化（输出1-3条字符串）。"
                + "如果没有面试洞察，输出空数组[]。\n"
                + "你必须严格输出 JSON，不要 Markdown、不要代码块、不要任何额外文本。字符串中的换行、引号和反斜杠必须按 JSON 标准转义；数组元素必须符合对应字段类型，不得使用未加引号的省略号，不得照抄示例内容。下面是一个合法 JSON 结构示例：\n"
                + "{\"overallScore\":72,\"summary\":\"...\",\"dimensions\":[{\"name\":\"完整性\",\"score\":18,\"maxScore\":25,\"comment\":\"...\"},"
                + "{\"name\":\"关键词匹配\",\"score\":17,\"maxScore\":25,\"comment\":\"...\"},"
                + "{\"name\":\"结构清晰度\",\"score\":19,\"maxScore\":25,\"comment\":\"...\"},"
                + "{\"name\":\"表达量化度\",\"score\":18,\"maxScore\":25,\"comment\":\"...\"}],"
                + "\"jdMatch\":\"...\","
                + "\"jdRequirements\":[{\"requirement\":\"熟悉 Java 并发\",\"evidence\":\"负责订单系统线程池调优\","
                + "\"status\":\"已具备\",\"action\":\"补充线程池参数与压测结果\"}],"
                + "\"sectionAdvice\":[{\"sectionName\":\"项目经历\",\"originalSummary\":\"...\","
                + "\"originalText\":\"原样摘录的原文\",\"rewrittenText\":\"改写后的完整段落\",\"suggestion\":\"...\"}],"
                + "\"interviewInsights\":[\"...\"]}";

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("简历内容：\n").append(safe(resumeText));

        if (jobDescription != null && !jobDescription.isBlank()) {
            userPrompt.append("\n\n岗位描述（JD）：\n").append(safe(jobDescription));
        }
        if (interviewInsights != null && !interviewInsights.isEmpty()) {
            userPrompt.append("\n\n面试历史洞察（该求职者在过往模拟面试中暴露的弱点）：");
            for (int i = 0; i < interviewInsights.size(); i++) {
                userPrompt.append("\n").append(i + 1).append(". ").append(interviewInsights.get(i));
            }
        }
        userPrompt.append("\n\n请严格按照指定JSON格式输出简历优化建议。");

        Map<String, Object> payload = chatJson(systemPrompt, userPrompt.toString(), 0.4, AiPurpose.RESUME);

        ResumeOptimizeResponse response = new ResumeOptimizeResponse();
        response.setOverallScore(asInteger(payload.get("overallScore")));
        response.setSummary(asString(payload.get("summary")));
        response.setJdMatch(asString(payload.get("jdMatch")));

        // Parse dimensions
        Object dimsObj = payload.get("dimensions");
        List<ResumeOptimizeResponse.ResumeDimension> dimensions = new ArrayList<>();
        if (dimsObj instanceof List<?> rawList) {
            for (Object item : rawList) {
                if (item instanceof Map<?, ?> dim) {
                    ResumeOptimizeResponse.ResumeDimension d = new ResumeOptimizeResponse.ResumeDimension();
                    d.setName(asString(dim.get("name")));
                    d.setScore(asInteger(dim.get("score")));
                    d.setMaxScore(asInteger(dim.get("maxScore")));
                    d.setComment(asString(dim.get("comment")));
                    dimensions.add(d);
                }
            }
        }
        response.setDimensions(dimensions);

        // Parse sectionAdvice
        Object sectionsObj = payload.get("sectionAdvice");
        List<ResumeOptimizeResponse.SectionAdvice> sectionAdvice = new ArrayList<>();
        if (sectionsObj instanceof List<?> rawSections) {
            for (Object item : rawSections) {
                if (item instanceof Map<?, ?> sec) {
                    ResumeOptimizeResponse.SectionAdvice sa = new ResumeOptimizeResponse.SectionAdvice();
                    sa.setSectionName(asString(sec.get("sectionName")));
                    sa.setOriginalSummary(asString(sec.get("originalSummary")));
                    sa.setSuggestion(asString(sec.get("suggestion")));
                    sa.setOriginalText(asString(sec.get("originalText")));
                    sa.setRewrittenText(asString(sec.get("rewrittenText")));
                    applySupplementHint(sa);
                    sectionAdvice.add(sa);
                }
            }
        }
        response.setSectionAdvice(sectionAdvice);

        // Parse jdRequirements（RS-06）
        Object jdReqObj = payload.get("jdRequirements");
        List<ResumeOptimizeResponse.JdRequirement> jdRequirements = new ArrayList<>();
        if (jdReqObj instanceof List<?> rawReqs) {
            for (Object item : rawReqs) {
                if (item instanceof Map<?, ?> req) {
                    ResumeOptimizeResponse.JdRequirement r = new ResumeOptimizeResponse.JdRequirement();
                    r.setRequirement(asString(req.get("requirement")));
                    r.setEvidence(asString(req.get("evidence")));
                    r.setStatus(normalizeJdStatus(asString(req.get("status"))));
                    r.setAction(asString(req.get("action")));
                    if (r.getRequirement() != null && !r.getRequirement().isBlank()) {
                        jdRequirements.add(r);
                    }
                }
            }
        }
        response.setJdRequirements(jdRequirements);

        // Parse interviewInsights
        Object insightsObj = payload.get("interviewInsights");
        List<String> insights = new ArrayList<>();
        if (insightsObj instanceof List<?> rawInsights) {
            for (Object item : rawInsights) {
                if (item != null && !item.toString().isBlank()) {
                    insights.add(item.toString());
                }
            }
        }
        response.setInterviewInsights(insights);

        // RR-02：实际简历结果不满足最小业务契约时直接失败，交由调用方走既有失败退款路径
        String contractError = AiBusinessResultValidator.resumeError(response);
        if (contractError != null) {
            log.warn("Resume result failed contract validation. error={}", contractError);
            throw new BusinessException(500, "AI 简历结果不完整，请重试（" + contractError + "）");
        }
        return response;
    }

    /**
     * 事实约束兜底（RS-07）：原文没有量化结果、改写稿也没给出数字时，
     * 标记「待补充」并给出该模块该补什么指标，而不是放任模型编一个百分比。
     */
    void applySupplementHint(ResumeOptimizeResponse.SectionAdvice advice) {
        String original = trimToNull(advice.getOriginalText()) != null
                ? advice.getOriginalText()
                : advice.getOriginalSummary();
        String rewritten = advice.getRewrittenText();
        if (hasQuantifiedData(original) || hasQuantifiedData(rewritten)) {
            advice.setNeedsSupplement(false);
            return;
        }
        advice.setNeedsSupplement(true);
        advice.setSupplementHint(buildSupplementHint(advice.getSectionName()));
    }

    boolean hasQuantifiedData(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.matches("(?s).*\\d{2,}.*") || text.contains("%") || text.contains("％")
                || text.contains("百分之");
    }

    private String buildSupplementHint(String sectionName) {
        String name = sectionName == null ? "" : sectionName;
        if (name.contains("项目")) {
            return "建议补充：项目规模（用户量/QPS/数据量）、你的贡献占比、性能或效率提升幅度";
        }
        if (name.contains("工作") || name.contains("经历")) {
            return "建议补充：团队规模、负责模块量级、业务指标提升幅度";
        }
        if (name.contains("技能")) {
            return "建议补充：熟练程度与使用年限，或对应的实战产出";
        }
        return "建议补充：可验证的量化结果（规模、数量、幅度）";
    }

    /**
     * 只接受三种匹配状态；模型给出别的说法时返回 null，前端不展示状态标签，
     * 避免出现「基本符合」这类既不能筛选也无法统计的中间态。
     */
    String normalizeJdStatus(String status) {
        String value = trimToNull(status);
        if (value == null) {
            return null;
        }
        // 判定顺序必须先负面后正面：「部分匹配」含「匹配」，若先判正面会被误归为已具备
        if (value.contains("缺失") || value.contains("没有") || value.contains("无")) {
            return "缺失";
        }
        if (value.contains("表达不足") || value.contains("部分") || value.contains("弱")) {
            return "表达不足";
        }
        if (value.contains("已具备") || value.contains("符合") || value.contains("匹配")) {
            return "已具备";
        }
        return null;
    }

    private Flux<String> splitSseLines(String rawChunk) {
        if (rawChunk == null || rawChunk.isBlank()) {
            return Flux.empty();
        }
        String normalized = rawChunk.replace("\r", "");
        String[] lines = normalized.split("\n");
        return Flux.fromArray(lines);
    }

    public String generateQuestions(String moduleName, String categoryName, int count,
                                      Integer difficulty, Integer type) {
        String systemPrompt = "你是一位资深技术面试官和出题专家。"
                + "请根据指定的知识模块，生成高质量的面试题目。"
                + "你必须严格输出 JSON 数组，不要 Markdown、不要代码块、不要任何额外文本。"
                + "JSON 格式：[{\"stem\":\"...\",\"type\":1,\"difficulty\":1,\"options\":[{\"key\":\"A\",\"text\":\"...\",\"correct\":true},...],\"analysis\":\"...\",\"tags\":\"...\"},...]"
                + "\ntype 取值：1=单选题（4个选项，恰好1个正确），2=多选题（4个选项，1-3个正确），3=判断题。"
                + "\ndifficulty 取值：1=简单，2=中等，3=困难。"
                + "\n判断题重要规则：type=3 时，options 必须恰好2项，key 必须分别为 \"T\" 和 \"F\"，text 分别为 \"正确\" 和 \"错误\"，只有一个 correct 为 true。示例："
                + "\n{\"stem\":\"Java中String是不可变的\",\"type\":3,\"difficulty\":1,\"options\":[{\"key\":\"T\",\"text\":\"正确\",\"correct\":true},{\"key\":\"F\",\"text\":\"错误\",\"correct\":false}],\"analysis\":\"...\",\"tags\":\"Java,String\"}"
                + "\n要求：题干清晰无歧义，干扰项合理有迷惑性，解析准确详细，tags 用逗号分隔的关键词。"
                + "\n确保每道题的正确答案确实是正确的，不要出现事实性错误。";
        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("模块：").append(moduleName);
        if (categoryName != null && !categoryName.isBlank()) {
            userPrompt.append("（分类：").append(categoryName).append("）");
        }
        userPrompt.append("\n生成数量：").append(count).append(" 题");
        if (difficulty != null) {
            String diffLabel = difficulty == 1 ? "简单" : difficulty == 2 ? "中等" : "困难";
            userPrompt.append("\n指定难度：").append(diffLabel);
        }
        if (type != null) {
            String typeLabel = type == 1 ? "单选题" : type == 2 ? "多选题" : "判断题";
            userPrompt.append("\n指定题型：").append(typeLabel);
        }
        userPrompt.append("\n请生成题目 JSON 数组。");
        return chat(systemPrompt, userPrompt.toString(), 0.8, resolveTimeoutMs(), AiPurpose.QUESTION_GENERATE);
    }

    @Data
    public static class ReviewFollowupResult {
        private String coverage;
        private String nextAbility;

        private String reviewContent;

        private String reviewType;

        private String followupContent;

        private Boolean typing;

        private Boolean finished;

        private Integer nextAlgoStep;
    }
}
