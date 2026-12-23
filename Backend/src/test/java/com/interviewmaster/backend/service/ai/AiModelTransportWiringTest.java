package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * 启动回归（BE-START-01）：AiModelTransport 存在测试用构造器时，Spring 仍必须能选中带 Builder 的构造器完成注入。
 */
class AiModelTransportWiringTest {

    @Test
    void springContextInstantiatesTransport() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        try {
            context.registerBean(WebClient.Builder.class, () -> WebClient.builder());
            context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
            context.registerBean(AiOutboundUrlGuard.class, () -> mock(AiOutboundUrlGuard.class));
            context.registerBean(AiModelTransport.class);
            context.refresh();
            assertNotNull(context.getBean(AiModelTransport.class));
        } finally {
            context.close();
        }
    }
}
