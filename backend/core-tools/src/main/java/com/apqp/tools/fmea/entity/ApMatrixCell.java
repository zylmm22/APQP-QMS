package com.apqp.tools.fmea.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** AP 矩阵单元格（S/O/D 组合 → H/M/L），k = s*100 + o*10 + d。 */
@Data
@TableName("ap_matrix")
public class ApMatrixCell {

    @TableId(type = IdType.INPUT)
    private Integer k;

    private Integer s;

    private Integer o;

    private Integer d;

    private String ap;
}
