package com.forestmind.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.forestmind.entity.*;
import com.forestmind.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;

/** F7.2 调用统计、F7.3 系统概览 */
@Service
@RequiredArgsConstructor
public class AdminService {
    private final AiCallLogMapper logMapper;
    private final SysUserMapper userMapper;
    private final ProjectMapper projectMapper;
    private final NoteRecordMapper recordMapper;
    private final ReportMapper reportMapper;

    public Map<String, Object> stats(int days) {
        LocalDate start = LocalDate.now().minusDays(days - 1L);
        Map<String, Map<String, Object>> byDay = new HashMap<>();
        for (Map<String, Object> r : logMapper.dailyStats(start.atStartOfDay())) byDay.put(String.valueOf(r.get("day")), r);
        List<Map<String, Object>> daily = new ArrayList<>();
        long calls = 0, tokens = 0, failed = 0, latSum = 0;
        java.math.BigDecimal cost = java.math.BigDecimal.ZERO;
        for (int i = 0; i < days; i++) {
            String d = start.plusDays(i).toString();
            Map<String, Object> r = byDay.get(d);
            long c = r == null ? 0 : num(r.get("calls")), t = r == null ? 0 : num(r.get("tokens")),
                    f = r == null ? 0 : num(r.get("failed")), l = r == null ? 0 : num(r.get("avgLatency"));
            calls += c; tokens += t; failed += f; latSum += l * c;
            java.math.BigDecimal dc = r == null || r.get("cost") == null ? java.math.BigDecimal.ZERO : new java.math.BigDecimal(String.valueOf(r.get("cost")));
            cost = cost.add(dc);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("day", d); m.put("calls", c); m.put("tokens", t); m.put("failed", f);
            m.put("failRate", c == 0 ? 0 : Math.round(f * 1000.0 / c) / 10.0); m.put("avgLatency", l);
            m.put("cost", dc.setScale(4, java.math.RoundingMode.HALF_UP));
            daily.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("daily", daily);
        out.put("rank", logMapper.userRank(start.atStartOfDay()));
        out.put("biz", logMapper.bizStats(start.atStartOfDay()));
        out.put("summary", Map.of("calls", calls, "tokens", tokens, "failed", failed,
                "failRate", calls == 0 ? 0 : Math.round(failed * 1000.0 / calls) / 10.0,
                "avgLatency", calls == 0 ? 0 : latSum / calls,
                "cost", cost.setScale(4, java.math.RoundingMode.HALF_UP)));
        return out;
    }

    public Map<String, Object> overview() {
        LocalDate today = LocalDate.now();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userCount", userMapper.selectCount(null));
        m.put("projectCount", projectMapper.selectCount(null));
        m.put("recordCount", recordMapper.selectCount(null));
        m.put("reportCount", reportMapper.selectCount(null));
        m.put("todayActive", userMapper.selectCount(new LambdaQueryWrapper<SysUser>().ge(SysUser::getLastLoginAt, today.atStartOfDay())));
        m.put("todayRecords", recordMapper.selectCount(new LambdaQueryWrapper<NoteRecord>().ge(NoteRecord::getCreatedAt, today.atStartOfDay())));
        m.put("todayCalls", logMapper.selectCount(new LambdaQueryWrapper<AiCallLog>().ge(AiCallLog::getCreatedAt, today.atStartOfDay())));
        return m;
    }

    private static long num(Object o) { return o == null ? 0 : ((Number) o).longValue(); }
}
