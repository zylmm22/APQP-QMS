package com.apqp.tools.project.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.apqp.dto.FormSchema;
import com.apqp.tools.apqp.entity.ApqpDeliverable;
import com.apqp.tools.apqp.entity.ApqpStage;
import com.apqp.tools.apqp.mapper.ApqpDeliverableMapper;
import com.apqp.tools.apqp.mapper.ApqpStageMapper;
import com.apqp.tools.apqp.service.FormSchemaService;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.ppap.entity.PpapElement;
import com.apqp.tools.ppap.entity.PpapSubmission;
import com.apqp.tools.ppap.mapper.PpapElementMapper;
import com.apqp.tools.ppap.mapper.PpapSubmissionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ProjectWorkspaceInitializer {
    record StageTemplate(String name, String objective) {}
    record DeliverableTemplate(int phase, String code, String name, String owner, int required) {}
    record ElementTemplate(String name, int required, int minLevel) {}

    // 与 V6 / V13 / V10 的质量策划口径一致，但不复制项目 1 的任何业务记录。
    static final List<StageTemplate> STAGES = List.of(
            new StageTemplate("策划和定义项目", "明确顾客要求、项目范围与目标，形成项目计划"),
            new StageTemplate("产品设计和开发", "完成产品设计、DFMEA 与设计验证计划"),
            new StageTemplate("过程设计和开发", "完成过程流程图、PFMEA、控制计划与作业文件"),
            new StageTemplate("产品和过程确认", "通过试生产验证过程能力与测量系统，提交 PPAP"),
            new StageTemplate("反馈评定和纠正措施", "量产后的持续改进、顾客满意与经验总结"));
    private static final List<List<String>> OWNERS = List.of(
            List.of("项目经理", "质量", "市场", "项目经理", "设计", "质量", "项目经理", "项目经理", "质量", "质量", "质量", "项目经理", "采购", "项目经理"),
            List.of("设计", "设计", "设计", "设计", "设计", "工艺", "设计", "设计", "设计", "设计", "设计", "质量", "工艺", "设计", "项目经理"),
            List.of("工艺", "工艺", "质量", "工艺", "工艺", "质量", "工艺", "设备", "质量", "工艺", "质量", "质量", "工艺", "项目经理"),
            List.of("生产", "质量", "质量", "质量", "质量", "质量", "质量", "质量", "工艺", "质量", "工艺", "项目经理"),
            List.of("质量", "质量", "质量", "质量", "质量", "质量", "项目经理", "质量"));
    private static final Set<String> OPTIONAL = Set.of("P2-13", "P2-14", "P3-13", "P4-08", "P5-08");
    static final List<ElementTemplate> ELEMENTS = List.of(
            new ElementTemplate("设计记录", 1, 1), new ElementTemplate("工程更改文件", 0, 2),
            new ElementTemplate("顾客工程批准", 0, 2), new ElementTemplate("设计 FMEA", 1, 2),
            new ElementTemplate("过程流程图", 1, 3), new ElementTemplate("过程 FMEA", 1, 3),
            new ElementTemplate("控制计划", 1, 3), new ElementTemplate("测量系统分析研究", 1, 3),
            new ElementTemplate("尺寸结果", 1, 3), new ElementTemplate("材料/性能试验结果", 1, 3),
            new ElementTemplate("初始过程研究", 1, 3), new ElementTemplate("合格实验室文件", 1, 3),
            new ElementTemplate("外观批准报告 AAR", 0, 3), new ElementTemplate("样品生产件", 1, 3),
            new ElementTemplate("标准样品", 1, 3), new ElementTemplate("检具与工装清单", 0, 3),
            new ElementTemplate("顾客特殊要求", 1, 3), new ElementTemplate("零件提交保证书 PSW", 1, 1));

    private final FormSchemaService schemaService;
    private final ApqpStageMapper stageMapper;
    private final ApqpDeliverableMapper deliverableMapper;
    private final FmeaHeaderMapper fmeaMapper;
    private final PpapSubmissionMapper submissionMapper;
    private final PpapElementMapper elementMapper;

    List<DeliverableTemplate> deliverableTemplates() {
        Map<String, FormSchema> schemas = new HashMap<>();
        schemaService.all().forEach(schema -> schemas.put(schema.getCode(), schema));
        List<DeliverableTemplate> result = new ArrayList<>();
        for (int phase = 1; phase <= OWNERS.size(); phase++) {
            List<String> owners = OWNERS.get(phase - 1);
            for (int n = 1; n <= owners.size(); n++) {
                String code = "P" + phase + "-" + String.format("%02d", n);
                FormSchema schema = schemas.get(code);
                if (schema == null || schema.getName() == null) {
                    throw new BizException(500, "项目初始化缺少表单模板：" + code);
                }
                result.add(new DeliverableTemplate(phase, code, schema.getName(), owners.get(n - 1), OPTIONAL.contains(code) ? 0 : 1));
            }
        }
        if (schemas.size() != result.size()) {
            throw new BizException(500, "项目初始化模板与交付物目录不一致");
        }
        return result.stream().sorted(Comparator.comparing(DeliverableTemplate::code)).toList();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void initialize(Long projectId) {
        List<DeliverableTemplate> templates = deliverableTemplates();
        Map<Integer, Long> stageIds = new HashMap<>();
        for (int phase = 1; phase <= STAGES.size(); phase++) {
            StageTemplate template = STAGES.get(phase - 1);
            ApqpStage stage = new ApqpStage();
            stage.setProjectId(projectId);
            stage.setPhase(phase);
            stage.setName(template.name());
            stage.setObjective(template.objective());
            stage.setStatus(phase == 1 ? "进行中" : "未开始");
            stage.setGateStatus("待评审");
            stageMapper.insert(stage);
            stageIds.put(phase, stage.getId());
        }
        for (DeliverableTemplate template : templates) {
            ApqpDeliverable item = new ApqpDeliverable();
            item.setProjectId(projectId);
            item.setStageId(stageIds.get(template.phase()));
            item.setPhase(template.phase());
            item.setCode(template.code());
            item.setName(template.name());
            item.setOwner(template.owner());
            item.setIsRequired(template.required());
            item.setStatus("未开始");
            item.setVersion("V1.0");
            deliverableMapper.insert(item);
        }
        for (String type : List.of("DFMEA", "PFMEA")) {
            FmeaHeader header = new FmeaHeader();
            header.setProjectId(projectId);
            header.setFmeaType(type);
            header.setTitle(type);
            header.setApVersion("AP-2019");
            header.setStatus("草稿");
            header.setRevision("r1");
            fmeaMapper.insert(header);
        }
        PpapSubmission submission = new PpapSubmission();
        submission.setProjectId(projectId);
        submission.setLevel(3);
        submission.setStatus("准备中");
        submissionMapper.insert(submission);
        for (int i = 0; i < ELEMENTS.size(); i++) {
            ElementTemplate template = ELEMENTS.get(i);
            PpapElement element = new PpapElement();
            element.setProjectId(projectId);
            element.setElementNo(i + 1);
            element.setName(template.name());
            element.setIsRequired(template.required());
            element.setMinLevel(template.minLevel());
            element.setStatus("未完成");
            elementMapper.insert(element);
        }
    }
}
