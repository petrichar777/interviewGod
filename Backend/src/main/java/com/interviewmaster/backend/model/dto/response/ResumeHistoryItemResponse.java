package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.Data;

/**
 * 简历优化历史条目（RS-05）。
 *
 * <p>只返回对比所需的轻量字段，不返回完整结果 JSON 与简历原文，
 * 避免历史列表把整份简历文本带下来。</p>
 */
@Data
public class ResumeHistoryItemResponse {

    private String taskId;

    /** 简历版本名称；用户未命名时由后端按目标岗位 + 时间生成 */
    private String resumeName;

    private String targetJob;

    private String status;

    private Integer overallScore;

    private String summary;

    /** 维度分，用于两次优化的维度对比 */
    private List<ResumeOptimizeResponse.ResumeDimension> dimensions;

    private String createdAt;
}
