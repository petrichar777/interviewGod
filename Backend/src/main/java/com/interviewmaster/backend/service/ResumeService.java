package com.interviewmaster.backend.service;

import com.interviewmaster.backend.exception.BusinessException;
import com.interviewmaster.backend.model.dto.response.ResumeParseResponse;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 简历文件解析与短时缓存（M06 / 11-D）。
 *
 * <p>解析结果按 {@code resumeFileId} 存 Redis 7 天，供创建面试与简历优化取用；
 * 扫描件、代码文件等识别不出简历内容的输入判为 FAILED，不返回半截正文。</p>
 *
 * <p>恢复说明：本文件在 2026-12-14 的磁盘异常中内容被清零，
 * 现按当日 10:03 构建产物 {@code ResumeService.class} 反编译恢复，
 * 常量、分支与错误文案与原实现一致，注释为恢复时补写。</p>
 */
@Service
public class ResumeService {

    private static final Logger log = LoggerFactory.getLogger(ResumeService.class);

    private static final long MAX_RESUME_FILE_SIZE = 5 * 1024 * 1024L;
    private static final Duration RESUME_FILE_TTL = Duration.ofDays(7);
    private static final String RESUME_FILE_KEY_PREFIX = "interview:resume:file:";

    /** 内容识别度阈值：>= 6 视为简历，3–5 为部分识别，< 3 判失败。 */
    private static final int RESUME_SCORE_PASS = 6;
    private static final int RESUME_SCORE_WARN = 3;

    private static final Pattern EMAIL_PATTERN = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");
    private static final Pattern PHONE_PATTERN = Pattern.compile("1[3-9]\\d{9}");
    private static final Pattern EDU_PATTERN = Pattern.compile("教育背景|学历|毕业院校|大学|学院|专业|学位|本科|硕士|博士");
    private static final Pattern WORK_PATTERN = Pattern.compile("工作经历|实习经历|就职|任职");
    private static final Pattern PROJECT_PATTERN = Pattern.compile("项目经验|项目经历");
    private static final Pattern DATE_PATTERN = Pattern.compile("\\d{4}[./年]\\d{1,2}");

    private final StringRedisTemplate stringRedisTemplate;

    public ResumeService(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public ResumeParseResponse parseResume(Long userId, MultipartFile file) {
        if (userId == null) {
            throw new BusinessException(401, "未登录");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请上传简历文件");
        }
        if (file.getSize() > MAX_RESUME_FILE_SIZE) {
            throw new BusinessException("文件大小不能超过5MB");
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new BusinessException("文件名不能为空");
        }
        String extension = resolveExtension(originalFilename);
        if (!isAllowedExtension(extension)) {
            throw new BusinessException("仅支持 pdf/doc/docx 格式");
        }
        List<String> warnings = new ArrayList<>();
        String extractedText = "";
        String parseStatus = "SUCCESS";
        try {
            extractedText = extractText(file, extension, warnings);
            if (extractedText == null) {
                extractedText = "";
            }
            extractedText = extractedText.trim();
            if (extractedText.isBlank()) {
                parseStatus = "FAILED";
                if (warnings.isEmpty()) {
                    warnings.add("未识别到可用文本，可能是扫描件。暂不支持 OCR，请粘贴简历正文");
                }
            } else {
                int resumeScore = detectResumeContent(extractedText);
                if (resumeScore < RESUME_SCORE_WARN) {
                    parseStatus = "FAILED";
                    warnings.add("未识别到简历内容，请上传简历文件");
                    extractedText = "";
                } else if (resumeScore < RESUME_SCORE_PASS) {
                    parseStatus = "PARTIAL";
                    warnings.add("内容识别度较低，请确认上传的是简历文件");
                } else if (!warnings.isEmpty()) {
                    parseStatus = "PARTIAL";
                }
            }
        } catch (Exception ex) {
            log.warn("Resume parse failed. format={}, reason={}", extension, ex.getClass().getSimpleName());
            parseStatus = "FAILED";
            warnings.add("文件解析失败，请检查文件内容或格式");
            extractedText = "";
        }
        String resumeFileId = UUID.randomUUID().toString().replace("-", "");
        persistResumeFile(userId, resumeFileId, originalFilename, file.getSize(), parseStatus, extractedText);
        ResumeParseResponse response = new ResumeParseResponse();
        response.setResumeFileId(resumeFileId);
        response.setFileName(originalFilename);
        response.setFileSize(file.getSize());
        response.setParseStatus(parseStatus);
        response.setExtractedText(extractedText);
        response.setWarnings(warnings);
        return response;
    }

    /**
     * 简历内容识别度打分：邮箱、手机号、教育/工作/项目关键词与日期。
     *
     * <p>分数够高但完全没有邮箱、手机号或教育背景时，多半是文档而非简历，按 3 分处理。
     * 纯代码文本（括号、分号占比高）判 0 分。</p>
     */
    private int detectResumeContent(String text) {
        if (text.length() < 30) {
            return 0;
        }
        boolean hasEmail = EMAIL_PATTERN.matcher(text).find();
        boolean hasPhone = PHONE_PATTERN.matcher(text).find();
        boolean hasEdu = EDU_PATTERN.matcher(text).find();
        boolean hasHardSignal = hasEmail || hasPhone || hasEdu;
        int score = 0;
        if (hasEmail) {
            score += 3;
        }
        if (hasPhone) {
            score += 3;
        }
        if (hasEdu) {
            score += 2;
        }
        if (WORK_PATTERN.matcher(text).find()) {
            score += 2;
        }
        if (PROJECT_PATTERN.matcher(text).find()) {
            score += 1;
        }
        if (DATE_PATTERN.matcher(text).find()) {
            score += 1;
        }
        if (score >= RESUME_SCORE_PASS && !hasHardSignal) {
            return 3;
        }
        if (score == 0) {
            int codeChars = 0;
            int nonSpace = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                    continue;
                }
                nonSpace++;
                if (c == '{' || c == '}' || c == '(' || c == ')' || c == ';'
                        || c == '=' || c == '<' || c == '>' || c == '[' || c == ']') {
                    codeChars++;
                }
            }
            if (nonSpace > 0 && (double) codeChars / (double) nonSpace > 0.3) {
                return 0;
            }
        }
        return score;
    }

    private void persistResumeFile(Long userId, String resumeFileId, String fileName, long fileSize,
                                   String parseStatus, String extractedText) {
        String key = RESUME_FILE_KEY_PREFIX + resumeFileId;
        HashMap<String, String> payload = new HashMap<>();
        payload.put("userId", String.valueOf(userId));
        payload.put("fileName", fileName);
        payload.put("fileSize", String.valueOf(fileSize));
        payload.put("parseStatus", parseStatus);
        payload.put("extractedText", extractedText == null ? "" : extractedText);
        stringRedisTemplate.opsForHash().putAll(key, payload);
        stringRedisTemplate.expire(key, RESUME_FILE_TTL);
    }

    private String extractText(MultipartFile file, String extension, List<String> warnings) throws IOException {
        return switch (extension) {
            case "pdf" -> extractPdfText(file);
            case "doc" -> extractDocText(file);
            case "docx" -> extractDocxText(file);
            default -> throw new BusinessException("仅支持 pdf/doc/docx 格式");
        };
    }

    private String extractPdfText(MultipartFile file) throws IOException {
        try (InputStream inputStream = file.getInputStream();
             PDDocument document = PDDocument.load(inputStream)) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document);
        }
    }

    private String extractDocText(MultipartFile file) throws IOException {
        try (InputStream inputStream = file.getInputStream();
             HWPFDocument document = new HWPFDocument(inputStream);
             WordExtractor extractor = new WordExtractor(document)) {
            return extractor.getText();
        }
    }

    private String extractDocxText(MultipartFile file) throws IOException {
        try (InputStream inputStream = file.getInputStream();
             XWPFDocument document = new XWPFDocument(inputStream)) {
            StringBuilder builder = new StringBuilder();
            for (XWPFParagraph paragraph : document.getParagraphs()) {
                if (paragraph == null || paragraph.getText() == null) {
                    continue;
                }
                if (!builder.isEmpty()) {
                    builder.append('\n');
                }
                builder.append(paragraph.getText());
            }
            return builder.toString();
        }
    }

    private boolean isAllowedExtension(String extension) {
        return "pdf".equals(extension) || "doc".equals(extension) || "docx".equals(extension);
    }

    private String resolveExtension(String fileName) {
        int lastDot = fileName.lastIndexOf('.');
        if (lastDot < 0 || lastDot == fileName.length() - 1) {
            throw new BusinessException("文件扩展名缺失");
        }
        return fileName.substring(lastDot + 1).toLowerCase(Locale.ROOT).trim();
    }
}
