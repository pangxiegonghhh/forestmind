package com.forestmind.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("sys_user")
public class SysUser {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    private String email;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String password;
    private String nickname;
    private String avatar;
    private String role;
    private Integer status;
    private Integer dailyQuota;
    private LocalDateTime lastLoginAt;
    @com.fasterxml.jackson.annotation.JsonIgnore
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String apiKeyEnc;
    private String apiModel;
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
