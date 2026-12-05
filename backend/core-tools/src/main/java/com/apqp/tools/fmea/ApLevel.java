package com.apqp.tools.fmea;

/**
 * AIAG-VDA FMEA 行动优先级（Action Priority）。
 *
 * <p>AP 由 S/O/D 组合查表得出，而不是三者相乘（旧 RPN 已废弃）。</p>
 */
public enum ApLevel {
    HIGH("H", "高"),
    MEDIUM("M", "中"),
    LOW("L", "低"),
    UNKNOWN("?", "未定义");

    private final String code;
    private final String label;

    ApLevel(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }
}
