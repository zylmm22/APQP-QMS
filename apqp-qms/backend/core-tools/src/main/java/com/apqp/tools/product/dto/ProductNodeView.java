package com.apqp.tools.product.dto;

import com.apqp.tools.product.entity.BizProductNode;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
public class ProductNodeView {

    private Long id;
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
    private List<ProductNodeView> children = new ArrayList<>();

    public static ProductNodeView of(BizProductNode node) {
        ProductNodeView view = new ProductNodeView();
        view.id = node.getId();
        view.projectId = node.getProjectId();
        view.parentId = node.getParentId();
        view.nodeType = node.getNodeType();
        view.code = node.getCode();
        view.name = node.getName();
        view.seq = node.getSeq();
        view.spec = node.getSpec();
        view.material = node.getMaterial();
        view.qty = node.getQty();
        view.isSpecial = node.getIsSpecial();
        view.specialSymbol = node.getSpecialSymbol();
        view.remark = node.getRemark();
        return view;
    }
}
