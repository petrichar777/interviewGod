package com.interviewmaster.backend.model.dto.response;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 训练辅助小结（T-10 / FR-07）。
 *
 * <p>报告需要中性标注「用过几次提示、跳过几次」，并列出被跳过的能力项。
 * 只做事实陈述，不使用贬义措辞——训练场次的存在本身就是为了练。</p>
 */
@Data
public class InterviewTrainingSummary {

    /** 使用「给点提示」的次数 */
    private Integer hintCount = 0;

    /** 使用「换个角度问」的次数（报告中按「跳过」口径展示） */
    private Integer skipCount = 0;

    /** 被跳过（换角度重问）的能力项；清单缺失时回落成「第 N 轮」 */
    private List<String> skippedAbilities = new ArrayList<>();
}
