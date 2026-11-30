package com.forestmind.dto;

import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 请求体定义 */
public final class Dtos {
    private Dtos() {}

    public record RegisterReq(
            @NotBlank(message = "用户名不能为空") @Size(min = 3, max = 20, message = "用户名长度 3-20") @Pattern(regexp = "^[A-Za-z0-9_]+$", message = "用户名只能包含字母、数字和下划线") String username,
            @NotBlank(message = "邮箱不能为空") @Email(message = "邮箱格式不正确") String email,
            @NotBlank(message = "密码不能为空") @Size(min = 6, max = 32, message = "密码长度 6-32") String password,
            String nickname) {}

    public record LoginReq(@NotBlank(message = "请输入用户名") String username, @NotBlank(message = "请输入密码") String password) {}

    public record ProfileReq(@Size(max = 50) String nickname, String avatar) {}

    public record PasswordReq(@NotBlank(message = "请输入原密码") String oldPassword, @NotBlank @Size(min = 6, max = 32, message = "新密码长度 6-32") String newPassword) {}

    public record ProjectReq(@NotBlank(message = "项目名称不能为空") @Size(max = 100) String name,
                             String goal, String background, LocalDate startDate, LocalDate endDate) {}

    public record RecordReq(@NotBlank(message = "记录内容不能为空") String content,
                            @NotBlank String recordType, LocalDateTime occurredAt, List<Long> attachmentIds,
                            List<String> tags, String title) {}

    /** 用户修正 AI 提取结果 */
    public record ExtractionReq(String title, String summary, List<ExtractionEntity> entities, List<String> tags) {}
    public record ExtractionEntity(String name, String type, String role) {}

    public record RelationReq(@NotNull Long sourceRecordId, @NotNull Long targetRecordId,
                              @NotBlank String relationType, String reason) {}

    public record RelationUpdateReq(String relationType, String reason) {}

    public record ConfirmReq(@NotBlank String action, String relationType) {}

    public record EntityRenameReq(@NotBlank String name) {}

    public record EntityMergeReq(@NotNull Long fromId, @NotNull Long toId) {}

    public record ReportReq(@NotBlank String reportType, @NotNull LocalDate rangeStart, @NotNull LocalDate rangeEnd, String title) {}

    public record ReportUpdateReq(String title, String content) {}

    public record ConfigReq(@NotBlank String key, String value) {}

    public record UserAdminReq(Integer status, String role, Integer dailyQuota) {}
}
