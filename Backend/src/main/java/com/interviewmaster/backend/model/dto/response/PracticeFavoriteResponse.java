package com.interviewmaster.backend.model.dto.response;

import lombok.Data;

/** 收藏操作结果（12-C）：重复收藏只保留一条，返回最新收藏总数。 */
@Data
public class PracticeFavoriteResponse {

    private Long questionId;

    private Boolean favorited;

    private Integer favoriteCount;
}
