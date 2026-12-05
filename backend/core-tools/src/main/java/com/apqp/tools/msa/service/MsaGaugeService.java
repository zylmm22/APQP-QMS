package com.apqp.tools.msa.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.msa.entity.MsaGauge;
import com.apqp.tools.msa.mapper.MsaGaugeMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 公司级量具台账。
 *
 * <p>台账不挂在项目下——同一台千分尺可能被多个项目引用，
 * 参数与校准状态只在台账里维护一份。</p>
 */
@Service
@RequiredArgsConstructor
public class MsaGaugeService {

    private static final Set<String> STATUS = Set.of("在用", "停用", "报废");

    private final MsaGaugeMapper gaugeMapper;

    public List<MsaGauge> list(String keyword, String status) {
        return gaugeMapper.selectList(Wrappers.<MsaGauge>lambdaQuery()
                .eq(StringUtils.hasText(status), MsaGauge::getStatus, status)
                .and(StringUtils.hasText(keyword), w -> w
                        .like(MsaGauge::getCode, keyword)
                        .or()
                        .like(MsaGauge::getName, keyword)
                        .or()
                        .like(MsaGauge::getGaugeType, keyword))
                .orderByAsc(MsaGauge::getCode));
    }

    /** 校准临期提醒：30 天内到期或已过期的在用量具。 */
    public List<Map<String, Object>> calibrationAlerts() {
        LocalDate today = LocalDate.now();
        LocalDate threshold = today.plusDays(30);
        List<Map<String, Object>> alerts = new ArrayList<>();
        for (MsaGauge gauge : gaugeMapper.selectList(Wrappers.<MsaGauge>lambdaQuery()
                .eq(MsaGauge::getStatus, "在用"))) {
            if (gauge.getNextCalibrate() == null) {
                continue;
            }
            long days = java.time.temporal.ChronoUnit.DAYS.between(today, gauge.getNextCalibrate());
            if (gauge.getNextCalibrate().isAfter(threshold)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", gauge.getId());
            item.put("code", gauge.getCode());
            item.put("name", gauge.getName());
            item.put("nextCalibrate", gauge.getNextCalibrate());
            item.put("daysLeft", days);
            item.put("level", days < 0 ? "逾期" : "临期");
            alerts.add(item);
        }
        alerts.sort((left, right) -> Long.compare(
                ((Number) left.get("daysLeft")).longValue(), ((Number) right.get("daysLeft")).longValue()));
        return alerts;
    }

    @Transactional
    public Long save(MsaGauge gauge) {
        validate(gauge);
        // 唯一索引不区分 deleted：已删除量具仍占着编号，先查全量避免 insert 抛 500。
        long duplicate = gaugeMapper.countCodeIncludingDeleted(gauge.getCode(),
                gauge.getId() == null ? -1L : gauge.getId());
        if (duplicate > 0) {
            throw new BizException(409, "量具编号已被占用（已删除量具也保留编号）：" + gauge.getCode());
        }
        if (gauge.getId() == null) {
            gaugeMapper.insert(gauge);
        } else {
            // 显式 set：清空校准日期/量程/部门等字段必须真正落库
            gaugeMapper.update(null, Wrappers.<MsaGauge>lambdaUpdate()
                    .eq(MsaGauge::getId, gauge.getId())
                    .set(MsaGauge::getCode, gauge.getCode())
                    .set(MsaGauge::getName, gauge.getName())
                    .set(MsaGauge::getGaugeType, gauge.getGaugeType())
                    .set(MsaGauge::getRangeMin, gauge.getRangeMin())
                    .set(MsaGauge::getRangeMax, gauge.getRangeMax())
                    .set(MsaGauge::getUnit, gauge.getUnit())
                    .set(MsaGauge::getResolution, gauge.getResolution())
                    .set(MsaGauge::getAccuracy, gauge.getAccuracy())
                    .set(MsaGauge::getDeptId, gauge.getDeptId())
                    .set(MsaGauge::getOwner, gauge.getOwner())
                    .set(MsaGauge::getStatus, gauge.getStatus())
                    .set(MsaGauge::getCalibratedAt, gauge.getCalibratedAt())
                    .set(MsaGauge::getNextCalibrate, gauge.getNextCalibrate())
                    .set(MsaGauge::getRemark, gauge.getRemark()));
        }
        return gauge.getId();
    }

    @Transactional
    public void delete(Long id) {
        MsaGauge gauge = gaugeMapper.selectById(id);
        if (gauge == null) {
            throw new BizException(404, "量具不存在");
        }
        gaugeMapper.deleteById(id);
    }

    private void validate(MsaGauge gauge) {
        if (!StringUtils.hasText(gauge.getCode())) {
            throw new BizException("量具编号不能为空");
        }
        if (!StringUtils.hasText(gauge.getName())) {
            throw new BizException("量具名称不能为空");
        }
        if (gauge.getStatus() != null && !STATUS.contains(gauge.getStatus())) {
            throw new BizException("量具状态只能是 在用 / 停用 / 报废");
        }
        if (!StringUtils.hasText(gauge.getUnit())) {
            throw new BizException("量具单位不能为空");
        }
        gauge.setUnit(gauge.getUnit().trim());
        if (gauge.getUnit().length() > 16) {
            throw new BizException("量具单位不能超过 16 个字符");
        }
        if (gauge.getRangeMin() != null && gauge.getRangeMax() != null
                && gauge.getRangeMin().compareTo(gauge.getRangeMax()) >= 0) {
            throw new BizException("量程下限必须小于上限");
        }
    }
}
