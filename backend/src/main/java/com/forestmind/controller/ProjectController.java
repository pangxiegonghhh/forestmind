package com.forestmind.controller;

import com.forestmind.common.PageResult;
import com.forestmind.common.Result;
import com.forestmind.dto.Dtos;
import com.forestmind.entity.*;
import com.forestmind.security.SecurityUtils;
import com.forestmind.service.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {
    private final ProjectService projectService;
    private final RecordService recordService;
    private final GraphService graphService;
    private final VersionService versionService;
    private final ReportService reportService;

    // ---------- M2 项目 ----------
    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String keyword, @RequestParam(required = false) String status) {
        return Result.ok(projectService.list(SecurityUtils.uid(), keyword, status));
    }

    @PostMapping
    public Result<Project> create(@Valid @RequestBody Dtos.ProjectReq req) { return Result.ok(projectService.create(SecurityUtils.uid(), req)); }

    @GetMapping("/{id}")
    public Result<Map<String, Object>> get(@PathVariable Long id) { return Result.ok(ProjectService.toMap(projectService.own(id))); }

    @PutMapping("/{id}")
    public Result<Project> update(@PathVariable Long id, @Valid @RequestBody Dtos.ProjectReq req) { return Result.ok(projectService.update(id, req)); }

    @PutMapping("/{id}/status")
    public Result<Void> status(@PathVariable Long id, @RequestBody Map<String, String> body) {
        projectService.setStatus(id, body.get("status")); return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) { projectService.delete(id); return Result.ok(); }

    @GetMapping("/{id}/overview")
    public Result<Map<String, Object>> overview(@PathVariable Long id) { return Result.ok(projectService.overview(id)); }

    // ---------- M3 记录 ----------
    @GetMapping("/{id}/records")
    public Result<PageResult<Map<String, Object>>> records(@PathVariable Long id,
            @RequestParam(required = false) String keyword, @RequestParam(required = false) String tag,
            @RequestParam(required = false) String type, @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "desc") String order,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return Result.ok(recordService.list(id, keyword, tag, type, status, order, page, Math.min(size, 200)));
    }

    @PostMapping("/{id}/records")
    public Result<NoteRecord> createRecord(@PathVariable Long id, @Valid @RequestBody Dtos.RecordReq req) {
        return Result.ok(recordService.create(id, req));
    }

    @GetMapping("/{id}/tags")
    public Result<List<Tag>> tags(@PathVariable Long id) { return Result.ok(recordService.tags(id)); }

    // ---------- M5 脉络 ----------
    @GetMapping("/{id}/graph")
    public Result<Map<String, Object>> graph(@PathVariable Long id) { return Result.ok(graphService.graph(id)); }

    @GetMapping("/{id}/relations/pending")
    public Result<List<Map<String, Object>>> pending(@PathVariable Long id) { return Result.ok(graphService.pending(id)); }

    @PostMapping("/{id}/relations/confirm-all")
    public Result<Integer> confirmAll(@PathVariable Long id) { return Result.ok(graphService.confirmAll(id)); }

    @PostMapping("/{id}/relations")
    public Result<RecordRelation> addRelation(@PathVariable Long id, @Valid @RequestBody Dtos.RelationReq req) {
        return Result.ok(graphService.addRelation(id, req));
    }

    @GetMapping("/{id}/entities")
    public Result<List<KgEntity>> entities(@PathVariable Long id) { return Result.ok(graphService.entities(id)); }

    @PostMapping("/{id}/entities/merge")
    public Result<Void> merge(@PathVariable Long id, @Valid @RequestBody Dtos.EntityMergeReq req) {
        graphService.mergeEntity(id, req.fromId(), req.toId()); return Result.ok();
    }

    @GetMapping("/{id}/versions")
    public Result<List<Map<String, Object>>> versions(@PathVariable Long id) {
        projectService.own(id); return Result.ok(versionService.list(id));
    }

    @GetMapping("/{id}/versions/{vid}/changes")
    public Result<List<GraphChange>> changes(@PathVariable Long id, @PathVariable Long vid) {
        projectService.own(id); return Result.ok(versionService.changes(id, vid));
    }

    @PostMapping("/{id}/versions/rollback")
    public Result<GraphVersion> rollback(@PathVariable Long id, @RequestBody Map<String, Integer> body) {
        projectService.ownWritable(id);
        return Result.ok(versionService.rollback(id, body.get("versionNo"), SecurityUtils.uid()));
    }

    // ---------- M6 成果 ----------
    @GetMapping("/{id}/reports")
    public Result<List<Report>> reports(@PathVariable Long id) { return Result.ok(reportService.list(id)); }

    @PostMapping(value = "/{id}/reports/generate", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter generate(@PathVariable Long id, @Valid @RequestBody Dtos.ReportReq req) { return reportService.generate(id, req); }
}
