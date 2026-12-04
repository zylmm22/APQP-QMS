package com.apqp.tools.fmea.service;

import com.apqp.tools.fmea.ApMatrix;
import com.apqp.tools.fmea.entity.ApMatrixCell;
import com.apqp.tools.fmea.mapper.ApMatrixMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AP 查表。
 *
 * <p>以数据库表为准（支持后续按 AIAG-VDA 原表逐格校对），
 * 启动时若 1000 格缺失则用 {@link ApMatrix} 内置规则补齐。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApMatrixService {

    private final ApMatrixMapper matrixMapper;
    private volatile Map<Integer, String> cache;

    public String lookup(int severity, int occurrence, int detection) {
        int s = clamp(severity);
        int o = clamp(occurrence);
        int d = clamp(detection);
        String ap = cells().get(key(s, o, d));
        return ap == null ? ApMatrix.lookup(s, o, d) : ap;
    }

    /** 启动自愈：缺失格按内置规则补齐，避免不同安装得到不同 AP。 */
    public int heal() {
        Map<Integer, String> existing = cells();
        int inserted = 0;
        for (int s = 1; s <= 10; s++) {
            for (int o = 1; o <= 10; o++) {
                for (int d = 1; d <= 10; d++) {
                    int k = key(s, o, d);
                    if (existing.containsKey(k)) {
                        continue;
                    }
                    ApMatrixCell cell = new ApMatrixCell();
                    cell.setK(k);
                    cell.setS(s);
                    cell.setO(o);
                    cell.setD(d);
                    cell.setAp(ApMatrix.lookup(s, o, d));
                    matrixMapper.insert(cell);
                    inserted++;
                }
            }
        }
        if (inserted > 0) {
            cache = null;
            log.info("AP 矩阵补齐 {} 格（共 1000 格）", inserted);
        }
        return inserted;
    }

    public Map<Integer, String> cells() {
        Map<Integer, String> local = cache;
        if (local == null) {
            List<ApMatrixCell> rows = matrixMapper.selectList(Wrappers.emptyWrapper());
            local = new HashMap<>(rows.size() * 2);
            for (ApMatrixCell row : rows) {
                local.put(row.getK(), row.getAp());
            }
            cache = local;
        }
        return local;
    }

    public void refresh() {
        cache = null;
    }

    public int key(int s, int o, int d) {
        return s * 100 + o * 10 + d;
    }

    private int clamp(int value) {
        return Math.max(1, Math.min(10, value));
    }
}
