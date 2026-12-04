package com.apqp.tools.fmea.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_header")
public class FmeaHeader extends BaseEntity {

    private Long projectId;

    /** DFMEA / PFMEA */
    private String fmeaType;

    private String title;

    private String apVersion;

    /** 草稿 / 已发布 */
    private String status;

    private String revision;

    private String approvedBy;

    private LocalDateTime approvedAt;

    /* ---------------- 第 1 步：规划和准备 ---------------- */

    /** 团队（跨职能成员） */
    private String planTeam;

    /** 分析范围：包含 / 不包含 */
    private String planScope;

    /** 进度安排 */
    private String planSchedule;

    /** 使用的工具（结构树 / 功能网 / P图 / AP 矩阵等） */
    private String planTools;

    /** 任务与目标（5T 中的 Task） */
    private String planTask;

    /** 第 7 步结果文件：结论与遗留风险 */
    private String summary;

    /** DFMEA 结构图（data URL），用于截图描点 */
    private String structureImage;
}
