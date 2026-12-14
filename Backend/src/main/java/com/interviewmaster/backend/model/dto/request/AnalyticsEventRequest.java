package com.interviewmaster.backend.model.dto.request;

import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * 埋点上报请求（COM-01）。前端按批上报，单批不超过 20 条。
 */
@Data
public class AnalyticsEventRequest {

    private List<EventItem> events;

    @Data
    public static class EventItem {

        /** 事件名，见接口文档的事件表；未登记的会被服务端丢弃 */
        private String eventName;

        /** 关联会话ID或任务ID，用于按场次去重 */
        private String sessionKey;

        /** 事件属性，只允许数值或短枚举，禁止携带正文 */
        private Map<String, Object> props;

        private Long clientTs;
    }
}
