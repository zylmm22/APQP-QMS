package com.apqp.tools.pfd.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 工艺流程图（PFD）。
 *
 * <p>pfdMode：INITIAL 初始流程图 / PROCESS 过程流程图。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_process_flow")
public class BizProcessFlow extends BaseEntity {

    private Long projectId;

    private String code;

    private String name;

    private String pfdMode;

    private String version;

    private String status;

    private String description;

    private LocalDateTime publishedAt;

    private String publishedBy;

    /** 截图底图（data URL），用于「描点建工序」。列表与画布不返回，按需单独取。 */
    private String imageData;

    private Integer imageWidth;

    private Integer imageHeight;
}
