package com.forestmind.service;

import com.forestmind.common.BizException;
import com.forestmind.entity.RecordAttachment;
import com.forestmind.mapper.RecordAttachmentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** F3.2 文件上传（存本地磁盘）+ F3.6 文本抽取（PDFBox / POI） */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileService {
    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("jpg", "IMAGE"), Map.entry("jpeg", "IMAGE"), Map.entry("png", "IMAGE"), Map.entry("gif", "IMAGE"),
            Map.entry("webp", "IMAGE"), Map.entry("bmp", "IMAGE"),
            Map.entry("pdf", "PDF"), Map.entry("docx", "DOC"), Map.entry("doc", "DOC"), Map.entry("pptx", "DOC"), Map.entry("ppt", "DOC"),
            Map.entry("txt", "TEXT"), Map.entry("md", "TEXT"));
    /** 本地抽取少于这么多字，视为扫描件或图片型文档，AUTO 模式下交给 DeepSeek 文件解析 */
    private static final int SCANNED_THRESHOLD = 50;
    private static final int MAX_TEXT = 20000;
    private final RecordAttachmentMapper mapper;
    private final AiGateway ai;
    private final ConfigService config;

    @Value("${forestmind.upload-dir}")
    private String uploadDir;

    private static final Map<String, String> AVATAR_TYPES = Map.of("jpg", "image/jpeg", "jpeg", "image/jpeg", "png", "image/png", "gif", "image/gif", "webp", "image/webp");

    /** 保存头像，返回可直接访问的 URL（/api/avatars/xxx.png，无需登录即可加载） */
    public String saveAvatar(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new BizException("请选择图片");
        if (file.getSize() > 2L * 1024 * 1024) throw new BizException("头像图片不能超过 2 MB");
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (!AVATAR_TYPES.containsKey(ext)) throw new BizException("头像只支持 jpg / png / gif / webp 图片");
        try {
            Path dir = Path.of(uploadDir, "avatars").toAbsolutePath();
            Files.createDirectories(dir);
            String fn = UUID.randomUUID().toString().replace("-", "") + "." + ext;
            file.transferTo(dir.resolve(fn));
            return "/api/avatars/" + fn;
        } catch (Exception e) {
            throw new BizException("头像保存失败：" + e.getMessage());
        }
    }

    public Path avatarPath(String fn) {
        if (!fn.matches("[0-9a-f]{32}\\.(jpg|jpeg|png|gif|webp)")) throw BizException.notFound("头像");
        Path p = Path.of(uploadDir, "avatars", fn).toAbsolutePath();
        if (!Files.exists(p)) throw BizException.notFound("头像");
        return p;
    }

    public String avatarType(String fn) { return AVATAR_TYPES.get(fn.substring(fn.lastIndexOf('.') + 1)); }

    public RecordAttachment upload(Long uid, MultipartFile file) {
        if (file.isEmpty()) throw new BizException("文件为空");
        if (file.getSize() > 20L * 1024 * 1024) throw new BizException("单个文件不能超过 20 MB");
        String name = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1); // 只取文件名；不用 Path.of，避免非 UTF-8 环境下中文文件名报错
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        String type = TYPES.get(ext);
        if (type == null) throw new BizException("只支持图片（jpg/png/webp/gif/bmp）、PDF、Word、PPT、txt、md 文件");
        try {
            String sub = LocalDate.now().toString().substring(0, 7);
            Path dir = Path.of(uploadDir, sub).toAbsolutePath();
            Files.createDirectories(dir);
            Path target = dir.resolve(UUID.randomUUID() + "." + ext);
            file.transferTo(target);
            RecordAttachment a = new RecordAttachment();
            a.setUserId(uid); a.setFileName(name); a.setFileType(type);
            a.setFileUrl(sub + "/" + target.getFileName()); a.setFileSize(file.getSize());
            a.setExtractedText(extract(target, type, name));
            a.setExtractSource("LOCAL");
            mapper.insert(a);
            return a;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("文件保存失败：" + e.getMessage());
        }
    }

    /** 抽取文件文本供 AI 解析；抽取失败不影响上传 */
    private String extract(Path p, String type, String name) {
        try {
            String text = switch (type) {
                case "PDF" -> {
                    try (PDDocument doc = Loader.loadPDF(p.toFile())) { yield new PDFTextStripper().getText(doc); }
                }
                case "DOC" -> {
                    if (!name.toLowerCase(Locale.ROOT).endsWith(".docx")) yield ""; // .doc / .ppt / .pptx 本地不抽取，交给 DeepSeek 文件解析
                    try (InputStream in = Files.newInputStream(p); XWPFDocument d = new XWPFDocument(in);
                         XWPFWordExtractor ex = new XWPFWordExtractor(d)) { yield ex.getText(); }
                }
                case "TEXT" -> Files.readString(p, StandardCharsets.UTF_8);
                default -> "";
            };
            text = text.replaceAll("\\s+\\n", "\n").trim();
            return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
        } catch (Exception e) {
            log.warn("文本抽取失败 {}: {}", name, e.getMessage());
            return "";
        }
    }

    /**
     * 解析前调用：按 ai.ocr.mode 把需要的附件交给 DeepSeek 文件解析 / OCR，结果写回 extracted_text。
     * 没有可用的 DeepSeek Key、或解析失败时，保留本地抽取结果，不影响记录解析。
     */
    public void enrichWithOcr(Long uid, Long projectId, Long recordId, java.util.List<RecordAttachment> list) {
        String mode = config.get("ai.ocr.mode").toUpperCase(Locale.ROOT);
        if ("OFF".equals(mode) || list.isEmpty()) return;
        AiGateway.Credential cred = ai.credential(uid);
        if (cred == null) return;
        com.forestmind.ai.DeepSeekOcrClient client = new com.forestmind.ai.DeepSeekOcrClient(config.get("ai.base-url"), cred.apiKey());
        for (RecordAttachment a : list) {
            if ("OCR".equals(a.getExtractSource()) || "TEXT".equals(a.getFileType())) continue;
            String local = a.getExtractedText() == null ? "" : a.getExtractedText().trim();
            boolean need = "ALWAYS".equals(mode) || "IMAGE".equals(a.getFileType()) || local.length() < SCANNED_THRESHOLD;
            if (!need) continue;
            long t0 = System.currentTimeMillis();
            try {
                var r = client.recognize(resolve(a), a.getFileName());
                String text = r.text().length() > MAX_TEXT ? r.text().substring(0, MAX_TEXT) : r.text();
                a.setExtractedText(text);
                a.setExtractSource("OCR");
                mapper.updateById(a);
                ai.logOcr(uid, projectId, recordId, r.pages(), r.inputTokens(), r.outputTokens(), System.currentTimeMillis() - t0, null);
            } catch (Exception e) {
                log.warn("DeepSeek 文件解析失败 {}: {}", a.getFileName(), e.getMessage());
                ai.logOcr(uid, projectId, recordId, 0, 0, 0, System.currentTimeMillis() - t0, String.valueOf(e.getMessage()));
            }
        }
    }

    public Path resolve(RecordAttachment a) {
        return Path.of(uploadDir).toAbsolutePath().resolve(a.getFileUrl());
    }
}
