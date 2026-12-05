package com.apqp.tools.ai;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 截图识别入口。
 *
 * <p>识别只返回草稿，不直接落库；前端让用户确认（可改名称/类型）后再调
 * {@code /fmea/structures/bulk} 或 {@code /pfd/flows/{id}/steps/bulk}。</p>
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiProperties properties;
    private final AiRecognitionService recognitionService;

    /** 前端据此显示「AI 识别」按钮是否可用。 */
    @GetMapping("/status")
    public R<Map<String, Object>> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        AiProperties.RuntimeConfig config = properties.snapshot();
        result.put("configured", config.configured());
        result.put("enabled", config.enabled());
        result.put("provider", config.provider());
        result.put("model", config.model());
        String hint;
        if (config.configured()) {
            hint = (config.isOllama() ? "本地 Ollama 模型 " : "云端兼容模型 ") + config.model()
                    + " 已配置；请确认后端能访问 " + config.baseUrl() + "，结果需人工确认后才会写入";
        } else if (!config.enabled()) {
            hint = "AI 已关闭：请到“系统管理 → AI 配置”启用并选择 Ollama 或云端 API";
        } else if (config.isOllama()) {
            hint = "Ollama 已选择但地址/模型未配置；请到“系统管理 → AI 配置”检查本地服务";
        } else {
            hint = "云端 AI 未配置 API Key：请到“系统管理 → AI 配置”填写，或配置 APQP_AI_API_KEY";
        }
        result.put("hint", hint);
        return R.ok(result);
    }

    /** 识别项目级产品结构图，结果由产品结构树确认后落库。 */
    @PostMapping("/product/structure")
    @SaCheckPermission("bom.edit")
    public R<Map<String, Object>> recognizeProductStructure(@RequestParam Long projectId) {
        return R.ok(recognitionService.recognizeProductStructure(projectId));
    }

    /** 识别 DFMEA 产品结构图。 */
    @PostMapping("/fmea/structure")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> recognizeFmeaStructure(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "DFMEA") String type) {
        return R.ok(recognitionService.recognizeFmeaStructure(projectId, type));
    }

    /** 识别 PFD 截图里的工序与流向。 */
    @PostMapping("/pfd/recognize")
    @SaCheckPermission("pfd.edit")
    public R<Map<String, Object>> recognizePfd(@RequestParam Long flowId) {
        return R.ok(recognitionService.recognizePfd(flowId));
    }

    /** 按 AIAG-VDA 2.3 为 FMEA 结构节点推荐功能与可测量要求草稿；不写库。 */
    @PostMapping("/fmea/functions")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> suggestFunctions(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @RequestParam Long structureId) {
        return R.ok(recognitionService.suggestFunctions(projectId, type, structureId));
    }

    /** 围绕一个 FMEA 结构节点生成候选失效链草稿；不写库、不评分、不发布。 */
    @PostMapping("/fmea/candidates")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> suggestFailureCandidates(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @RequestParam Long structureId) {
        return R.ok(recognitionService.suggestFailureCandidates(projectId, type, structureId));
    }
}
