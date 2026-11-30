package com.forestmind.common;

import com.baomidou.mybatisplus.core.metadata.IPage;
import lombok.AllArgsConstructor;
import lombok.Data;
import java.util.List;

@Data
@AllArgsConstructor
public class PageResult<T> {
    private long total;
    private List<T> records;
    public static <T> PageResult<T> of(IPage<T> p) { return new PageResult<>(p.getTotal(), p.getRecords()); }
}
