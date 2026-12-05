package com.apqp.tools.apqp.dto;

import java.util.Map;

/**
 * 交付物保存请求。
 *
 * <p><b>不含 {@code isRequired}</b>：是否必选是门径卡点的判定依据，
 * 只能由种子数据／模板决定。早期把它放在请求体里，等于让任何有编辑权的人
 * 一键解除「必选未批准不得通过门径」的硬性卡点，因此已从请求中移除；
 * 旧客户端多传该字段会被 Jackson 忽略。</p>
 *
 * @param name    交付物名称
 * @param owner   责任岗位
 * @param content 一句话结论
 * @param fields  表单字段值
 * @param tables  表单表格数据（每张表是一个行对象数组）
 * @param sign    签署栏
 */
public record DeliverableSaveRequest(
        String name,
        String owner,
        String content,
        Map<String, String> fields,
        Map<String, java.util.List<Map<String, String>>> tables,
        Map<String, String> sign
) {
}
