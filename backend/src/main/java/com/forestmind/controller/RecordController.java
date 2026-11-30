package com.forestmind.controller;

import com.forestmind.common.BizException;
import com.forestmind.common.Result;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.NoteRecord;
import com.forestmind.entity.RecordAttachment;
import com.forestmind.mapper.RecordAttachmentMapper;
import com.forestmind.security.SecurityUtils;
import com.forestmind.service.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class RecordController {
    private final RecordService recordService;
    private final GraphService graphService;
    private final ReportService reportService;
    private final FileService fileService;
    private final RecordAttachmentMapper attachmentMapper;

    // ---------- 记录 ----------
    @PutMapping("/api/records/{id}/extraction")
    public Result<Map<String, Object>> updateExtraction(@PathVariable Long id, @RequestBody Dtos.ExtractionReq req) {
        recordService.updateExtraction(id, req);
        return Result.ok(recordService.detail(id));
    }

    @GetMapping("/api/records/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) { return Result.ok(recordService.detail(id)); }

    @PutMapping("/api/records/{id}")
    public Result<NoteRecord> update(@PathVariable Long id, @Valid @RequestBody Dtos.RecordReq req) { return Result.ok(recordService.update(id, req)); }

    @DeleteMapping("/api/records/{id}")
    public Result<Void> delete(@PathVariable Long id) { recordService.delete(id); return Result.ok(); }

    @PostMapping("/api/records/{id}/reparse")
    public Result<Void> reparse(@PathVariable Long id) { recordService.reparse(id); return Result.ok(); }

    // ---------- 关系与实体 ----------
    @PostMapping("/api/relations/{id}/confirm")
    public Result<Void> confirm(@PathVariable Long id, @Valid @RequestBody Dtos.ConfirmReq req) { graphService.confirm(id, req); return Result.ok(); }

    @PutMapping("/api/relations/{id}")
    public Result<Void> updateRelation(@PathVariable Long id, @RequestBody Dtos.RelationUpdateReq req) { graphService.updateRelation(id, req); return Result.ok(); }

    @DeleteMapping("/api/relations/{id}")
    public Result<Void> deleteRelation(@PathVariable Long id) { graphService.deleteRelation(id); return Result.ok(); }

    @PutMapping("/api/entities/{id}")
    public Result<Void> rename(@PathVariable Long id, @Valid @RequestBody Dtos.EntityRenameReq req) { graphService.renameEntity(id, req.name()); return Result.ok(); }

    // ---------- 成果 ----------
    @GetMapping("/api/reports/{id}")
    public Result<Map<String, Object>> report(@PathVariable Long id) { return Result.ok(reportService.detail(id)); }

    @PutMapping("/api/reports/{id}")
    public Result<Void> updateReport(@PathVariable Long id, @RequestBody Dtos.ReportUpdateReq req) { reportService.update(id, req); return Result.ok(); }

    @PostMapping("/api/reports/{id}/regenerate")
    public Result<Void> regenerate(@PathVariable Long id) { reportService.regenerate(id); return Result.ok(); }

    @DeleteMapping("/api/reports/{id}")
    public Result<Void> deleteReport(@PathVariable Long id) { reportService.delete(id); return Result.ok(); }

    // ---------- 文件 ----------
    @PostMapping("/api/files")
    public Result<RecordAttachment> upload(@RequestParam("file") MultipartFile file) { return Result.ok(fileService.upload(SecurityUtils.uid(), file)); }

    @DeleteMapping("/api/files/{id}")
    public Result<Void> deleteFile(@PathVariable Long id) {
        RecordAttachment a = ownFile(id);
        attachmentMapper.deleteById(a.getId());
        return Result.ok();
    }

    /** 附件预览 / 下载：图片 inline，其余附件下载；img 标签用 ?token= 传 JWT */
    @GetMapping("/api/files/{id}")
    public ResponseEntity<FileSystemResource> file(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean download) {
        RecordAttachment a = ownFile(id);
        Path p = fileService.resolve(a);
        if (!Files.exists(p)) throw BizException.notFound("文件");
        MediaType type = MediaTypeFactory.getMediaType(a.getFileName()).orElse(MediaType.APPLICATION_OCTET_STREAM);
        ContentDisposition cd = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(a.getFileName(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().contentType(type).header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .body(new FileSystemResource(p));
    }

    private RecordAttachment ownFile(Long id) {
        RecordAttachment a = attachmentMapper.selectById(id);
        if (a == null) throw BizException.notFound("文件");
        if (!a.getUserId().equals(SecurityUtils.uid())) throw BizException.forbidden();
        return a;
    }
}
