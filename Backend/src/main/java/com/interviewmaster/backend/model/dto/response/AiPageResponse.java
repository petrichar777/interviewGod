package com.interviewmaster.backend.model.dto.response;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 统一分页结构（page 从 1 开始） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiPageResponse<T> {

    private List<T> items;

    private long total;

    private int page;

    private int size;
}
