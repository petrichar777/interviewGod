package com.interviewmaster.backend.model.dto.request;

import lombok.Data;

@Data
public class ResumeOptimizeRequest {

    private String resumeText;

    private String jobDescription;

    /** 简历版本名称（RS-05），可选；为空时后端自动生成 */
    private String resumeName;

    /** 目标岗位（RS-05），可选；用于多岗位版本区分 */
    private String targetJob;
}
