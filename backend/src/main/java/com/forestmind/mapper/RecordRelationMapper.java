package com.forestmind.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.forestmind.entity.RecordRelation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RecordRelationMapper extends BaseMapper<RecordRelation> {
    /** 版本回退时恢复被逻辑删除的数据 */
    @Update("UPDATE record_relation SET deleted = 0 WHERE id = #{id}")
    int restore(@Param("id") Long id);
}
