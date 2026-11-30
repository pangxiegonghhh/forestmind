package com.forestmind.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.forestmind.entity.NoteRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface NoteRecordMapper extends BaseMapper<NoteRecord> {

    /** 项目内下一个编号（含已删除记录，编号不复用） */
    @org.apache.ibatis.annotations.Select("SELECT COALESCE(MAX(seq_no), 0) + 1 FROM record WHERE project_id = #{pid}")
    int nextSeq(@org.apache.ibatis.annotations.Param("pid") Long projectId);

    /** 项目最近 N 天每日记录数（项目概览趋势图） */
    @Select("""
            SELECT DATE_FORMAT(occurred_at, '%Y-%m-%d') AS day, COUNT(*) AS cnt
            FROM record WHERE project_id = #{projectId} AND deleted = 0 AND occurred_at >= #{since}
            GROUP BY DATE_FORMAT(occurred_at, '%Y-%m-%d') ORDER BY day
            """)
    List<Map<String, Object>> dailyCount(@Param("projectId") Long projectId, @Param("since") LocalDateTime since);

    /** 与给定实体共享的历史记录（关联判断候选） */
    @Select("""
            <script>
            SELECT DISTINCT r.* FROM record r JOIN record_entity re ON re.record_id = r.id AND re.deleted = 0
            WHERE r.project_id = #{projectId} AND r.deleted = 0 AND r.id != #{excludeId}
              AND r.occurred_at &lt;= #{before}
              AND re.entity_id IN <foreach collection="entityIds" item="e" open="(" separator="," close=")">#{e}</foreach>
            ORDER BY r.occurred_at DESC LIMIT #{limit}
            </script>
            """)
    List<NoteRecord> findBySharedEntities(@Param("projectId") Long projectId, @Param("excludeId") Long excludeId,
                                          @Param("before") LocalDateTime before,
                                          @Param("entityIds") List<Long> entityIds, @Param("limit") int limit);
}
