package com.interviewmaster.backend.service.ai;

import com.interviewmaster.backend.mapper.AiModelAuditMapper;
import com.interviewmaster.backend.model.entity.AiModelAudit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 失败审计的独立事务写入器。
 *
 * <p>RR-03：绑定激活/恢复的失败审计必须在业务外层事务回滚后仍然持久化；
 * 通过独立 Spring Bean + {@link Propagation#REQUIRES_NEW} 保证代理生效。
 * 成功审计不在此处调用，仍跟随业务事务提交，避免「业务回滚但审计写成功」。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiModelAuditWriter {

    private final AiModelAuditMapper auditMapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void writeFailure(Long actorId, String action, String purpose, String target,
                             String beforeJson, String afterJson) {
        try {
            AiModelAudit audit = new AiModelAudit();
            audit.setActorId(actorId == null ? 0L : actorId);
            audit.setAction(truncate(action, 40));
            audit.setPurpose(truncate(purpose, 32));
            audit.setTarget(target == null ? "" : truncate(target, 200));
            audit.setBeforeJson(truncate(beforeJson, 2000));
            audit.setAfterJson(truncate(afterJson, 2000));
            audit.setResult("FAILED");
            auditMapper.insert(audit);
        } catch (Exception ex) {
            // 审计失败不得掩盖原始业务异常；只记录异常类型，不打印内容
            log.error("AI 模型管理失败审计独立写入异常。action={}, errorClass={}",
                    action, ex.getClass().getName());
        }
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
