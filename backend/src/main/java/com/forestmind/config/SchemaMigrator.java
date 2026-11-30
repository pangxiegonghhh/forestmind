package com.forestmind.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 增量升级：schema.sql 只会创建不存在的表，旧版本已经建好的库需要在这里补列、改默认值。
 * 每一步都先检查再执行，可重复运行。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class SchemaMigrator implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final com.forestmind.service.ConfigService configService;
    private final org.springframework.data.redis.core.StringRedisTemplate redis;
    private final com.forestmind.security.CryptoUtil crypto;

    @Override
    public void run(ApplicationArguments args) {
        addColumn("sys_user", "api_key_enc", "VARCHAR(512) COMMENT '用户自己的 DeepSeek API Key（AES-GCM 加密）'");
        addColumn("sys_user", "api_model", "VARCHAR(50) COMMENT '用户自选模型名'");
        addColumn("ai_call_log", "cache_hit_tokens", "INT DEFAULT 0 COMMENT '输入命中缓存的 token 数'");
        addColumn("ai_call_log", "cost", "DECIMAL(12,6) DEFAULT 0 COMMENT '本次调用花费（元）'");
        addColumn("record_attachment", "extract_source", "VARCHAR(20) COMMENT 'LOCAL / OCR'");
        // DeepSeek 已改用 deepseek-flash / deepseek-v4-pro，旧模型名迁移过去
        int n = jdbc.update("UPDATE sys_config SET config_value = 'deepseek-flash' WHERE config_key = 'ai.model' AND config_value IN ('deepseek-chat', 'deepseek-reasoner', 'deepseek-v4-flash')");
        n += jdbc.update("UPDATE sys_user SET api_model = NULL WHERE api_model IN ('deepseek-chat', 'deepseek-reasoner')");
        if (n > 0) log.info("已把旧模型名迁移为 deepseek-flash");
        // 记录改为项目内独立编号 #1 #2 …，并增加短标题
        addColumn("record", "title", "VARCHAR(60) COMMENT '短标题（AI 生成，用户可改）' AFTER project_id");
        if (addColumn("record", "seq_no", "INT COMMENT '项目内编号' AFTER project_id")) {
            jdbc.update("UPDATE record r JOIN (SELECT id, ROW_NUMBER() OVER (PARTITION BY project_id ORDER BY occurred_at, id) AS rn FROM record) t "
                    + "ON r.id = t.id SET r.seq_no = t.rn");
            log.info("已按发生时间为旧记录生成项目内编号");
        }
        addColumn("record_history", "change_type", "VARCHAR(20) DEFAULT 'CONTENT' COMMENT 'CONTENT / AI_EDIT'");
        addColumn("report", "error_msg", "VARCHAR(500) COMMENT '生成失败原因'");
        // 关系方向统一为“旧记录 → 新记录”。旧版是“新记录 → 被关联的历史记录”，先记下是谁解析产生的，再把方向反过来
        if (addColumn("record_relation", "origin_record_id", "BIGINT COMMENT '由哪条记录的 AI 解析产生' AFTER target_record_id")) {
            jdbc.update("UPDATE record_relation SET origin_record_id = source_record_id WHERE source = 'AI'");
        }
        int flipped = jdbc.update("UPDATE record_relation rr JOIN record a ON a.id = rr.source_record_id JOIN record b ON b.id = rr.target_record_id "
                + "SET rr.source_record_id = b.id, rr.target_record_id = a.id "
                + "WHERE a.occurred_at > b.occurred_at OR (a.occurred_at = b.occurred_at AND a.id > b.id)");
        if (flipped > 0) log.info("数据库升级：{} 条关系已改为“旧记录 → 新记录”方向", flipped);
        // 信息提取 Prompt 增加短标题字段
        jdbc.update("UPDATE sys_config SET config_value = REPLACE(config_value, '{\"summary\":', '{\"title\":\"不超过12字的短标题\",\"summary\":') "
                + "WHERE config_key = 'prompt.extract' AND config_value NOT LIKE '%\"title\"%'");
        configService.reload();
        migrateUserKeys();
        // 关系图缓存的结构随版本变化（新增编号、短标题），启动时清掉，按需重建
        try {
            var keys = redis.keys("graph:*");
            if (keys != null && !keys.isEmpty()) redis.delete(keys);
        } catch (Exception e) { log.warn("清理关系图缓存失败：{}", e.getMessage()); }
    }

    /** 用旧版公开默认根密钥加密的用户 Key：解开后用当前根密钥重新加密，用户无需重填 */
    private void migrateUserKeys() {
        int ok = 0, bad = 0;
        for (var row : jdbc.queryForList("SELECT id, api_key_enc FROM sys_user WHERE api_key_enc IS NOT NULL AND api_key_enc <> ''")) {
            try {
                String re = crypto.reencryptIfLegacy(String.valueOf(row.get("api_key_enc")));
                if (re != null) { jdbc.update("UPDATE sys_user SET api_key_enc = ? WHERE id = ?", re, row.get("id")); ok++; }
            } catch (Exception e) { bad++; }
        }
        if (ok > 0) log.info("安全升级：{} 个用户的 API Key 已改用新的根密钥加密", ok);
        if (bad > 0) log.warn("{} 个用户的 API Key 无法解密（根密钥被更换过），需要用户在个人设置里重新填写", bad);
    }

    private boolean addColumn(String table, String column, String ddl) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, table, column);
        if (c != null && c == 0) {
            jdbc.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + ddl);
            log.info("数据库升级：{} 新增列 {}", table, column);
            return true;
        }
        return false;
    }
}
