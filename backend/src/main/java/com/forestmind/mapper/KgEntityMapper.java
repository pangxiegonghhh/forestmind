package com.forestmind.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.forestmind.entity.KgEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface KgEntityMapper extends BaseMapper<KgEntity> {
    /** 版本回退时恢复被逻辑删除的数据 */
    @Update("UPDATE entity SET deleted = 0 WHERE id = #{id}")
    int restore(@Param("id") Long id);

    /** 重新统计项目内各实体被提及次数（决定关系图节点大小） */
    @Update("""
            UPDATE entity e SET mention_count = (
              SELECT COUNT(*) FROM record_entity re JOIN record r ON r.id = re.record_id AND r.deleted = 0
              WHERE re.entity_id = e.id AND re.deleted = 0)
            WHERE e.project_id = #{projectId}
            """)
    int refreshMentionCount(@Param("projectId") Long projectId);
}
