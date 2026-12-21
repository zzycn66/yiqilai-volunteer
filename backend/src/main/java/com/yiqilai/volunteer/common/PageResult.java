package com.yiqilai.volunteer.common;

import java.util.List;

public record PageResult<T>(List<T> items, long page, long size, long total, long pages) {
    public static <T> PageResult<T> of(List<T> items, long page, long size, long total) {
        long pages = size <= 0 ? 0 : (total + size - 1) / size;
        return new PageResult<>(items, page, size, total, pages);
    }
}
