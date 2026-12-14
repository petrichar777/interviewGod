package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

/**
 * 训练动作结果（T-10）。返回剩余次数与封顶标记，前端据此置灰按钮、提示「用过后评级封顶」。
 */
@Data
public class InterviewActionResponse {

    /** HINT / REPHRASE */
    private String type;

    /** 动作产出内容：一句方向性提示，或换角度后的追问 */
    private String content;

    /** 落到会话里的消息 ID，前端可直接插入消息流 */
    private Long messageId;

    private Integer turnNo;

    /** 该动作剩余可用次数（用完后为 0） */
    private Integer remaining;

    /** 本轮评级已被压到 IMPROVE 上限（用过提示即 true） */
    private Boolean capped;

    /** true 表示走了本地模板降级，非模型生成 */
    private Boolean degraded;
}
