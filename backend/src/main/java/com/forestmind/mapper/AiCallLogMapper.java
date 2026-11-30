package com.forestmind.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.forestmind.entity.AiCallLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AiCallLogMapper extends BaseMapper<AiCallLog> {

    /** 按日统计调用次数、token 用量、失败率、平均耗时 */
    @Select("""
            SELECT DATE_FORMAT(created_at, '%Y-%m-%d') AS day,
                   COUNT(*) AS calls,
                   COALESCE(SUM(prompt_tokens + completion_tokens), 0) AS tokens,
                   COALESCE(SUM(CASE WHEN success = 0 THEN 1 ELSE 0 END), 0) AS failed,
                   COALESCE(ROUND(AVG(latency_ms)), 0) AS avgLatency,
                   COALESCE(SUM(cost), 0) AS cost
            FROM ai_call_log
            WHERE created_at >= #{since}
            GROUP BY DATE_FORMAT(created_at, '%Y-%m-%d')
            ORDER BY day
            """)
    List<Map<String, Object>> dailyStats(@Param("since") LocalDateTime since);

    /** 用户调用排行 */
    @Select("""
            SELECT u.id AS userId, u.username, u.nickname, COUNT(l.id) AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COALESCE(SUM(l.cost), 0) AS cost
            FROM ai_call_log l JOIN sys_user u ON u.id = l.user_id
            WHERE l.created_at >= #{since}
            GROUP BY u.id, u.username, u.nickname
            ORDER BY calls DESC LIMIT 10
            """)
    List<Map<String, Object>> userRank(@Param("since") LocalDateTime since);

    @Select("""
            SELECT biz_type AS bizType, COUNT(*) AS calls FROM ai_call_log
            WHERE created_at >= #{since} GROUP BY biz_type
            """)
    List<Map<String, Object>> bizStats(@Param("since") LocalDateTime since);

    /** 个人消费：真实调用（不含 MOCK 演示）的次数、token、花费（元） */
    @Select("""
            SELECT COUNT(*) AS calls,
                   COALESCE(SUM(prompt_tokens + completion_tokens), 0) AS tokens,
                   COALESCE(SUM(cost), 0) AS cost
            FROM ai_call_log
            WHERE user_id = #{uid} AND created_at >= #{since} AND model NOT LIKE 'mock%'
            """)
    Map<String, Object> userCost(@Param("uid") Long uid, @Param("since") LocalDateTime since);

    @Select("""
            SELECT id, biz_type AS bizType, model, prompt_tokens AS promptTokens, completion_tokens AS completionTokens,
                   cache_hit_tokens AS cacheHitTokens, COALESCE(cost, 0) AS cost, success, created_at AS createdAt
            FROM ai_call_log WHERE user_id = #{uid} AND model NOT LIKE 'mock%'
            ORDER BY id DESC LIMIT 8
            """)
    List<Map<String, Object>> userRecent(@Param("uid") Long uid);

    /** 演示数据：把模拟历史记录的解析日志时间对齐到记录发生时间，使调用统计图有历史曲线 */
    @org.apache.ibatis.annotations.Update("""
            UPDATE ai_call_log l JOIN record r ON r.id = l.biz_id
            SET l.created_at = DATE_ADD(r.occurred_at, INTERVAL 2 MINUTE)
            WHERE l.biz_type IN ('EXTRACT', 'RELATE') AND r.project_id = #{projectId}
            """)
    int alignDemoLogs(@Param("projectId") Long projectId);
}
