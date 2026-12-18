package com.interviewmaster.backend.service;

import com.interviewmaster.backend.mapper.KnowledgePointMapper;
import com.interviewmaster.backend.model.entity.KnowledgePoint;
import com.interviewmaster.backend.util.ServiceUtils;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 题目标签 → 知识点关系的统一写入口（12-A / B04）。
 *
 * <p>后台新建、编辑、导入、AI 生成与草稿发布都走这里，保证「关键能搜到」与
 * 「按知识点筛得到」使用同一份数据。旧 {@code im_question.tags} 仍然保留，
 * 关闭新读后旧搜索不受影响。</p>
 *
 * <p>规范名规则与迁移脚本一致：去首尾空格、转小写、去内部空格。
 * 单个标签超过 64 字符不入库（与列宽一致，避免被截断成另一个知识点），
 * 只记录日志留人工处理。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgePointSyncService {

    private static final int MAX_TAG_LENGTH = 64;
    private static final long GLOBAL_SCOPE_ID = 0L;

    private final KnowledgePointMapper knowledgePointMapper;

    /**
     * 按题目当前 tags 同步知识点关系：新增、删除、保留一次完成。
     *
     * @return 实际关联的知识点数量
     */
    public int syncQuestionPoints(Long questionId, String tags) {
        if (questionId == null) {
            return 0;
        }
        List<Long> desired = resolvePointIds(questionId, tags);
        List<Long> existing = knowledgePointMapper.listPointIdsByQuestionId(questionId);
        if (existing == null) {
            existing = List.of();
        }
        Set<Long> existingSet = new LinkedHashSet<>(existing);
        Set<Long> desiredSet = new LinkedHashSet<>(desired);

        List<Long> toRemove = new ArrayList<>();
        for (Long pointId : existingSet) {
            if (!desiredSet.contains(pointId)) {
                toRemove.add(pointId);
            }
        }
        if (!toRemove.isEmpty()) {
            knowledgePointMapper.deleteQuestionPoints(questionId, toRemove);
        }
        for (Long pointId : desiredSet) {
            if (!existingSet.contains(pointId)) {
                knowledgePointMapper.insertQuestionPoint(questionId, pointId);
            }
        }
        return desiredSet.size();
    }

    /** 题目被彻底删除时清理关系，避免留下孤儿关联。 */
    public void removeQuestionPoints(Long questionId) {
        if (questionId == null) {
            return;
        }
        knowledgePointMapper.deleteAllQuestionPoints(questionId);
    }

    private List<Long> resolvePointIds(Long questionId, String tags) {
        List<Long> pointIds = new ArrayList<>();
        Set<String> normalizedNames = new LinkedHashSet<>();
        if (tags == null || tags.contains(";") || tags.contains("|")) return pointIds;
        for (String tag : ServiceUtils.splitTags(tags)) {
            String trimmed = tag.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.codePointCount(0, trimmed.length()) > MAX_TAG_LENGTH) {
                log.warn("Skip over-long knowledge tag. questionId={}, length={}, tag={}",
                        questionId, trimmed.length(), trimmed);
                continue;
            }
            String normalized = normalize(trimmed);
            if (normalized.isEmpty() || !normalizedNames.add(normalized)) {
                continue;
            }
            pointIds.add(ensurePoint(trimmed, normalized));
        }
        return pointIds;
    }

    private Long ensurePoint(String name, String normalizedName) {
        KnowledgePoint existed = knowledgePointMapper.selectByScopeAndNormalized(GLOBAL_SCOPE_ID, normalizedName);
        if (existed != null) {
            return existed.getId();
        }
        KnowledgePoint point = new KnowledgePoint();
        point.setScopeId(GLOBAL_SCOPE_ID);
        point.setName(name);
        point.setNormalizedName(normalizedName);
        point.setStatus(0);
        point.setSort(0);
        try {
            knowledgePointMapper.insert(point);
            return point.getId();
        } catch (DuplicateKeyException ex) {
            // 并发创建同一知识点：回读已存在的行
            KnowledgePoint current = knowledgePointMapper.selectByScopeAndNormalized(GLOBAL_SCOPE_ID, normalizedName);
            if (current != null) {
                return current.getId();
            }
            throw ex;
        }
    }

    private String normalize(String value) {
        return value.replace(" ", "").replace("\u3000", "").toLowerCase(Locale.ROOT);
    }
}
