package com.interviewmaster.backend.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.interviewmaster.backend.mapper.AiModelAuditMapper;
import com.interviewmaster.backend.model.entity.AiModelAudit;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** RR-03：失败审计通过独立事务代理写入，外层事务回滚不影响失败审计提交 */
class AiModelAuditWriterTest {

    @Configuration
    @EnableTransactionManagement
    static class TxProxyConfig {
    }

    private static final class RecordingTxManager implements PlatformTransactionManager {
        final java.util.List<TransactionDefinition> definitions = new java.util.ArrayList<>();
        int commits;
        int rollbacks;

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            definitions.add(definition);
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
            commits++;
        }

        @Override
        public void rollback(TransactionStatus status) {
            rollbacks++;
        }
    }

    @Test
    void failed_audit_uses_requires_new_and_survives_outer_rollback() {
        AiModelAuditMapper mapper = mock(AiModelAuditMapper.class);
        RecordingTxManager txManager = new RecordingTxManager();
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        try {
            context.register(TxProxyConfig.class);
            context.registerBean(PlatformTransactionManager.class, () -> txManager);
            context.registerBean(AiModelAuditMapper.class, () -> mapper);
            context.registerBean(AiModelAuditWriter.class);
            context.refresh();
            AiModelAuditWriter writer = context.getBean(AiModelAuditWriter.class);

            TransactionTemplate outer = new TransactionTemplate(txManager);
            try {
                outer.execute(status -> {
                    writer.writeFailure(7L, "BINDING_RESTORE", "INTERVIEW", "legacy", "{}", null);
                    throw new IllegalStateException("outer business transaction rolled back");
                });
            } catch (IllegalStateException expected) {
                // 外层按预期回滚
            }

            // 1 次外层 REQUIRED + 1 次内部 REQUIRES_NEW；内部 commit，外层 rollback
            assertEquals(2, txManager.definitions.size());
            assertEquals(Propagation.REQUIRES_NEW.value(), txManager.definitions.get(1).getPropagationBehavior());
            assertEquals(1, txManager.commits);
            assertEquals(1, txManager.rollbacks);
            verify(mapper).insert(any(AiModelAudit.class));
        } finally {
            context.close();
        }
    }

    @Test
    void audit_insert_failure_does_not_mask_business_exception() throws Exception {
        AiModelAuditMapper mapper = mock(AiModelAuditMapper.class);
        when(mapper.insert(any(AiModelAudit.class))).thenThrow(new IllegalStateException("db error"));
        AiModelAuditWriter writer = new AiModelAuditWriter(mapper);
        writer.writeFailure(7L, "BINDING_ACTIVATE", "INTERVIEW", "model:9", "{}", null);
        verify(mapper).insert(any(AiModelAudit.class));

        var method = AiModelAuditWriter.class.getMethod("writeFailure",
                Long.class, String.class, String.class, String.class, String.class, String.class);
        var tx = method.getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        assertTrue(tx != null && tx.propagation() == Propagation.REQUIRES_NEW);
    }
}
