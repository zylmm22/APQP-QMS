package com.apqp.tools.product.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 产品结构树节点（BOM）。
 *
 * <p>nodeType：系统 / 子系统 / 零件 / 特性。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_product_node")
public class BizProductNode extends BaseEntity {

    private Long projectId;

    private Long parentId;

    private String nodeType;

    private String code;

    private String name;

    private Integer seq;

    private String spec;

    private String material;

    private BigDecimal qty;

    private Integer isSpecial;

    private String specialSymbol;

    private String remark;
}
