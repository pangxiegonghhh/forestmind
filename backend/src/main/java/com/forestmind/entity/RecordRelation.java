package com.forestmind.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("record_relation")
public class RecordRelation {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long sourceRecordId;
    private Long targetRecordId;
    /** 由哪条记录的 AI 解析产生（重新解析时据此撤销），手动添加的为空 */
    private Long originRecordId;
    private String relationType;
    private BigDecimal confidence;
    private String reason;
    private String status;
    private String source;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime confirmedAt;
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
