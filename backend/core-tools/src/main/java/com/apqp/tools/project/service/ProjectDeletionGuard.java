package com.apqp.tools.project.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.apqp.entity.ApqpDeliverable;
import com.apqp.tools.apqp.entity.ApqpStage;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.ppap.entity.PpapElement;
import com.apqp.tools.ppap.entity.PpapSubmission;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 只接受由初始化器生成且从未填写的精确空骨架，包括逻辑删除历史。 */
@Component
@RequiredArgsConstructor
public class ProjectDeletionGuard {
    private final JdbcTemplate jdbc;
    private final ProjectWorkspaceInitializer initializer;

    public void requireEmpty(Long projectId) {
        for (String table : List.of("biz_process_flow", "biz_product_node", "biz_product_structure_image", "control_plan",
                "spc_measurement", "msa_study", "biz_floor_plan", "ppap_package")) {
            if (count("SELECT COUNT(*) FROM " + table + " WHERE project_id = ?", projectId) > 0) {
                reject("存在工具业务记录（" + table + "）");
            }
        }
        if (count("SELECT COUNT(*) FROM msa_plan WHERE project_id = ? OR origin_deliverable_id IN "
                + "(SELECT id FROM apqp_deliverable WHERE project_id = ?)", projectId, projectId) > 0) {
            reject("存在 MSA 计划或交付物来源记录");
        }
        if (count("SELECT COUNT(*) FROM fmea_structure WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId) > 0
                || count("SELECT COUNT(*) FROM fmea_row WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId) > 0) {
            reject("存在 FMEA 分析或结构记录");
        }

        List<ApqpStage> stages = rows("apqp_stage", ApqpStage.class, projectId);
        if (stages.size() != ProjectWorkspaceInitializer.STAGES.size()) reject("阶段骨架不完整");
        Map<Integer, Long> stageIds = new HashMap<>();
        for (ApqpStage stage : stages) {
            int phase = stage.getPhase() == null ? 0 : stage.getPhase();
            if (phase < 1 || phase > 5 || stageIds.put(phase, stage.getId()) != null) reject("阶段骨架异常");
            var template = ProjectWorkspaceInitializer.STAGES.get(phase - 1);
            if (!alive(stage.getDeleted()) || !Objects.equals(template.name(), stage.getName())
                    || !Objects.equals(template.objective(), stage.getObjective())
                    || !Objects.equals(phase == 1 ? "进行中" : "未开始", stage.getStatus())
                    || !"待评审".equals(stage.getGateStatus())
                    || hasText(stage.getGateReviewer(), stage.getGateComment())
                    || stage.getGateReviewedAt() != null || stage.getStartedAt() != null || stage.getFinishedAt() != null) {
                reject("阶段已有变更或门径评审记录");
            }
        }

        List<ApqpDeliverable> deliverables = rows("apqp_deliverable", ApqpDeliverable.class, projectId);
        Map<String, ProjectWorkspaceInitializer.DeliverableTemplate> templates = new HashMap<>();
        initializer.deliverableTemplates().forEach(item -> templates.put(item.code(), item));
        if (deliverables.size() != templates.size()) reject("交付物骨架不完整");
        for (ApqpDeliverable item : deliverables) {
            var template = templates.remove(item.getCode());
            if (template == null || !alive(item.getDeleted())
                    || !Objects.equals(template.phase(), item.getPhase())
                    || !Objects.equals(stageIds.get(template.phase()), item.getStageId())
                    || !Objects.equals(template.name(), item.getName())
                    || !Objects.equals(template.owner(), item.getOwner())
                    || !Objects.equals(template.required(), item.getIsRequired())
                    || !"未开始".equals(item.getStatus()) || !"V1.0".equals(item.getVersion())
                    || hasText(item.getContent(), item.getDataJson(), item.getFormRev(), item.getSubmittedBy(),
                    item.getApprovedBy(), item.getRejectReason())
                    || item.getSubmittedAt() != null || item.getApprovedAt() != null) {
                reject("交付物已有填写、变更或审批记录");
            }
        }

        List<FmeaHeader> headers = rows("fmea_header", FmeaHeader.class, projectId);
        if (headers.size() != 2 || headers.stream().map(FmeaHeader::getFmeaType).distinct().count() != 2) reject("FMEA 骨架异常");
        for (FmeaHeader header : headers) {
            if (!alive(header.getDeleted()) || !List.of("DFMEA", "PFMEA").contains(header.getFmeaType())
                    || !Objects.equals(header.getFmeaType(), header.getTitle())
                    || !"AP-2019".equals(header.getApVersion()) || !"草稿".equals(header.getStatus())
                    || !"r1".equals(header.getRevision()) || header.getApprovedAt() != null
                    || hasText(header.getApprovedBy(), header.getPlanTeam(), header.getPlanScope(), header.getPlanSchedule(),
                    header.getPlanTools(), header.getPlanTask(), header.getSummary(), header.getStructureImage())) {
                reject("FMEA 已有规划、填写或发布记录");
            }
        }

        List<PpapSubmission> submissions = rows("ppap_submission", PpapSubmission.class, projectId);
        if (submissions.size() != 1) reject("PPAP 骨架异常");
        PpapSubmission submission = submissions.getFirst();
        if (!alive(submission.getDeleted()) || !Objects.equals(3, submission.getLevel())
                || !"准备中".equals(submission.getStatus()) || submission.getRequestedAt() != null || submission.getApprovedAt() != null
                || hasText(submission.getSubmissionReason(), submission.getCustomer(), submission.getOrganization(),
                submission.getPartRevision(), submission.getRequestedBy(), submission.getApprovedBy())) {
            reject("PPAP 已有填写或提交记录");
        }
        List<PpapElement> elements = rows("ppap_element", PpapElement.class, projectId);
        if (elements.size() != 18 || elements.stream().map(PpapElement::getElementNo).distinct().count() != 18) reject("PPAP 要素骨架异常");
        for (PpapElement element : elements) {
            int number = element.getElementNo() == null ? 0 : element.getElementNo();
            if (number < 1 || number > 18) reject("PPAP 要素编号异常");
            var template = ProjectWorkspaceInitializer.ELEMENTS.get(number - 1);
            if (!alive(element.getDeleted()) || !Objects.equals(template.name(), element.getName())
                    || !Objects.equals(template.required(), element.getIsRequired())
                    || !Objects.equals(template.minLevel(), element.getMinLevel())
                    || !"未完成".equals(element.getStatus()) || hasText(element.getEvidence(), element.getNote())) {
                reject("PPAP 要素已有证据或状态变更");
            }
        }
    }

    private <T> List<T> rows(String table, Class<T> type, Long projectId) {
        // table 仅由本类固定白名单传入；原始查询有意包含 deleted=1 的历史。
        return jdbc.query("SELECT * FROM " + table + " WHERE project_id = ?", BeanPropertyRowMapper.newInstance(type), projectId);
    }

    private long count(String sql, Object... args) {
        Long count = jdbc.queryForObject(sql, Long.class, args);
        return count == null ? 0 : count;
    }

    private boolean alive(Integer deleted) {
        return Integer.valueOf(0).equals(deleted);
    }

    private boolean hasText(String... values) {
        for (String value : values) if (StringUtils.hasText(value)) return true;
        return false;
    }

    private void reject(String reason) {
        throw new BizException(409, reason + "，项目不能删除");
    }
}
