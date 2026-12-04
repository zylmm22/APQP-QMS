package com.apqp.common.core;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;

/**
 * 分页响应体。
 *
 * <p>计数字段用 int 而不是 long：全局 Jackson 配置把所有 Long 序列化成字符串
 * （保护雪花 ID 精度），分页总数/页码跟着变成字符串，前端拿去做大小比较会按字典序出错。
 * 分页数字不会超过 int 范围，这里保持 JSON number。</p>
 */
public record PageResult<T>(int total, int page, int size, List<T> records) {

    public static <T> PageResult<T> of(IPage<T> page) {
        return new PageResult<>((int) page.getTotal(), (int) page.getCurrent(),
                (int) page.getSize(), page.getRecords());
    }

    public static <T> PageResult<T> of(IPage<?> page, List<T> records) {
        return new PageResult<>((int) page.getTotal(), (int) page.getCurrent(),
                (int) page.getSize(), records);
    }
}
