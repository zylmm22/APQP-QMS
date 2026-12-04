package com.apqp.tools.fmea.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_action")
public class FmeaAction extends BaseEntity {

    private Long rowId;

    /** 预防 / 探测 */
    private String actionType;

    private String description;

    private String owner;

    private LocalDate dueDate;

    private String status;
}
