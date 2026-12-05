package com.apqp.tools.fmea.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * FMEA 分析行：一个失效链 = 失效影响（FE）+ 失效模式（FM）+ 失效原因（FC）。
 *
 * <p>S/O/D 由服务端查表得 AP，前端只做预览。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_row")
public class FmeaRow extends BaseEntity {

    private Long fmeaId;

    private Long structureId;

    private Integer seq;

    /** 失效影响 */
    private String feDesc;

    /** 失效影响范围：本厂 / 下工序 / 最终用户。 */
    private String impactScope;

    /** 失效模式 */
    private String fmDesc;

    /** 失效原因 */
    private String fcDesc;

    /** 失效原因分类（人 / 机 / 料 / 法 / 环）。 */
    private String causeCategory;

    /** 现行预防控制 */
    private String pcDesc;

    /** 现行探测控制 */
    private String dcDesc;

    private Integer severity;

    private Integer occurrence;

    private Integer detection;

    /** H / M / L，服务端查表写入 */
    private String ap;

    /** 处置决定（AP=H 必填）：降低 / 接受 / 转移 */
    private String decision;

    private String decisionNote;

    private String charNo;

    private String specialSymbol;

    /* ---------------- 第 6 步：优化 ---------------- */

    /** 建议措施 */
    private String actionDesc;

    private String actionOwner;

    /** 目标完成日期 */
    private java.time.LocalDate actionDue;

    /** 未开始 / 进行中 / 已完成 / 已取消 */
    private String actionStatus;

    /** 实际采取的措施 */
    private String actionTaken;

    /** 实际完成日期 */
    private java.time.LocalDate actionDoneAt;

    /** 措施后重评 */
    private Integer postSeverity;

    private Integer postOccurrence;

    private Integer postDetection;

    /** 措施后 AP，服务端按措施后 S/O/D 重新查表 */
    private String postAp;

    private String remark;

    /** MANUAL 人工录入 / AI_ASSISTED AI 候选经人工确认后写入。 */
    private String source;
}
