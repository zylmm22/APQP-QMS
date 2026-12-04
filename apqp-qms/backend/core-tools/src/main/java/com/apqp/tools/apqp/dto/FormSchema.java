package com.apqp.tools.apqp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * APQP 交付物表单模板。
 *
 * <p>表单结构与业务数据分离：模板放在 classpath:forms/*.json，升级模板不影响已填数据，
 * 只通过 {@code form_rev} 标记出「数据是旧版模板填的」。</p>
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class FormSchema {

    private String code;

    private String name;

    /** 模板版本，写入交付物的 form_rev */
    private String rev;

    /** 依据的标准条款，显示在表单抬头 */
    private String standard;

    /** 这份表单解决什么问题——直接告诉填写人「为什么要有这张表」 */
    private String purpose;

    /** 若该交付物由专用模块产出（FMEA / PFD / CP / SPC / MSA / PPAP），这里给出跳转入口 */
    private ModuleLink module;

    private List<Section> sections = new ArrayList<>();

    /** 是否附签署栏（编制 / 审核 / 批准） */
    private boolean sign = true;

    /** 签署角色，默认 编制 / 审核 / 批准；PSW 等需顾客签字的表单可追加「顾客代表」 */
    private List<String> signRoles = new ArrayList<>();

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ModuleLink {
        private String key;
        private String arg;
        private String label;
        private String path;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Section {
        private String key;
        private String title;
        /** fields / table */
        private String type;
        private List<Field> fields = new ArrayList<>();
        private List<Column> columns = new ArrayList<>();
        /** 表格初始行数 */
        private Integer rows;
        /**
         * 预置行：清单类表单把标准条目印在表上，填写人只做判定。
         * 固定列（fixed）的取值来自这里，用户不能改。
         */
        private List<Map<String, String>> defaultRows = new ArrayList<>();
        /** 要求每一行都完成——PPAP 要素核对这类必须逐条判定的清单 */
        private boolean requireAllRows;
        /** 行数锁定：标准清单不允许增删行，避免漏项或改动标准条目 */
        private boolean lockRows;
        private boolean required;
        private String hint;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Field {
        private String k;
        private String label;
        /** text / textarea / date / number / select */
        private String type = "text";
        /** 栅格宽度，12 为整行，6 为半行，4 为三分之一 */
        private Integer span = 12;
        private boolean required;
        private String hint;
        private String placeholder;
        private String defaultValue;
        private List<String> options = new ArrayList<>();
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Column {
        private String k;
        private String label;
        private Integer width;
        /** text / date / number / select */
        private String type = "text";
        private List<String> options = new ArrayList<>();
        private String hint;
        /** 固定列：表格中预先印好的内容，只读，且不计入「该行是否已填」 */
        private boolean fixed;

        /**
         * 预置文本列：模板给了一个基线值，用户可以直接改。
         *
         * <p>与 {@link #fixed} 的区别只在「能不能改」；共同点是<b>预置行里的这类单元格
         * 不算用户填写</b>——否则 DVP&amp;R 那种整表预置的交付物一打开就是 100% 完成。</p>
         */
        private boolean prefilled;
    }
}
