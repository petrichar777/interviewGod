package com.interviewmaster.backend.model;

import com.interviewmaster.backend.model.dto.response.CoveragePlanItem;
import com.interviewmaster.backend.model.dto.response.InterviewBrief;
import com.interviewmaster.backend.model.dto.response.PrecheckQuestion;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 一次预检调用产出的三件东西（T-11 / D-1）。
 *
 * <p>brief 与 abilities 必须来自同一次模型调用，禁止拆成两次请求：
 * 拆开会让创建会话的耗时翻倍，也拿不到「信息缺口 → 澄清问题」的因果关系。</p>
 */
@Data
public class PrecheckResult {

    private InterviewBrief brief = InterviewBrief.empty();

    private List<CoveragePlanItem> abilities = new ArrayList<>();

    private List<PrecheckQuestion> questions = new ArrayList<>();

    public boolean isEmpty() {
        return abilities.isEmpty() && questions.isEmpty()
                && (brief.getSummary() == null || brief.getSummary().isBlank());
    }
}
