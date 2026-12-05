package com.apqp;

import com.apqp.common.exception.BizException;
import com.apqp.tools.ai.AiRecognitionService;
import com.apqp.tools.ai.AiVisionService;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.product.mapper.BizProductStructureImageMapper;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * FMEA 功能分析 AI（AIAG-VDA 2.3）的草稿生成：上下文边界、PFMEA 工序补充、
 * 去重与可测量要求校验，以及权限/发布/归属门禁。
 */
class FmeaAiFunctionTests {

    private final AiVisionService vision = mock(AiVisionService.class);
    private final FmeaHeaderMapper headerMapper = mock(FmeaHeaderMapper.class);
    private final FmeaStructureMapper structureMapper = mock(FmeaStructureMapper.class);
    private final FmeaRowMapper rowMapper = mock(FmeaRowMapper.class);
    private final BizProcessFlowMapper flowMapper = mock(BizProcessFlowMapper.class);
    private final BizProcessStepMapper stepMapper = mock(BizProcessStepMapper.class);
    private final BizProductStructureImageMapper productImageMapper = mock(BizProductStructureImageMapper.class);
    private final ApqpProjectMapper projectMapper = mock(ApqpProjectMapper.class);
    private final ProjectAccessService access = mock(ProjectAccessService.class);

    private final AiRecognitionService service = new AiRecognitionService(
            vision, headerMapper, structureMapper, rowMapper, flowMapper, stepMapper,
            productImageMapper, projectMapper, access);

    @Test
    void usesPfdStepContextAndDropsDuplicateAndIncompleteCandidates() throws Exception {
        when(headerMapper.selectOne(any())).thenReturn(header("PFMEA", "草稿"));
        FmeaStructure focus = focus(true);
        FmeaStructure parent = node(5L, 1L, null, "过程项目", "线束总装");
        parent.setFunctionDesc("完成线束装配");
        parent.setRequirement("节拍 ≤ 60 s");
        FmeaStructure child = node(11L, 1L, 10L, "过程工作要素", "压接模具");
        when(structureMapper.selectById(10L)).thenReturn(focus);
        when(structureMapper.selectList(any())).thenReturn(List.of(parent, focus, child));
        when(stepMapper.selectById(77L)).thenReturn(step());
        when(flowMapper.selectById(9L)).thenReturn(flow(1L));
        when(vision.complete(anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[
                  {"functionDesc":"完成 线束装配","requirement":"节拍≤60s","rationale":"重复"},
                  {"functionDesc":"固定压接模具","requirement":"","rationale":"缺少要求"},
                  {"functionDesc":"压接端子与导线","requirement":"压接高度 1.8±0.1 mm，拉脱力≥80 N","rationale":"依据 PFD 关键特性"}
                ]}
                """));

        Map<String, Object> result = service.suggestFunctions(1L, "PFMEA", 10L);

        assertEquals(1, result.get("count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> candidates = (List<Map<String, Object>>) result.get("candidates");
        assertEquals("压接端子与导线", candidates.getFirst().get("functionDesc"));
        assertEquals("压接高度 1.8±0.1 mm，拉脱力≥80 N", candidates.getFirst().get("requirement"));
        String warnings = result.get("warnings").toString();
        assertTrue(warnings.contains("重复"));
        assertTrue(warnings.contains("缺少可测量要求"));
        assertTrue(warnings.contains("尚未填写功能/要求"));

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(prompt.capture());
        String text = prompt.getValue();
        assertTrue(text.contains("【FMEA 类型】PFMEA"));
        assertTrue(text.contains("【上级链】过程项目 线束总装"));
        assertTrue(text.contains("【直接子节点】过程工作要素 压接模具"));
        assertTrue(text.contains("【PFD 工序信息】工序 OP20 端子压接"));
        assertTrue(text.contains("输入：导线与端子"));
        assertTrue(text.contains("输出：压接组件"));
        assertTrue(text.contains("关键特性：压接高度 1.8±0.1mm"));
        assertTrue(text.contains("功能 完成线束装配"));
        verify(access).requireWritableMember(1L);
    }

    @Test
    void dfmeaDoesNotLoadPfdStep() throws Exception {
        when(headerMapper.selectOne(any())).thenReturn(header("DFMEA", "草稿"));
        FmeaStructure focus = focus(true);
        focus.setNodeType("子系统");
        when(structureMapper.selectById(10L)).thenReturn(focus);
        when(structureMapper.selectList(any())).thenReturn(List.of(focus));
        when(vision.complete(anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[{"functionDesc":"传递扭矩","requirement":"额定扭矩 ≥ 200 N·m"}]}
                """));

        Map<String, Object> result = service.suggestFunctions(1L, "DFMEA", 10L);

        assertEquals(1, result.get("count"));
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(prompt.capture());
        assertTrue(prompt.getValue().contains("【PFD 工序信息】无"));
        verifyNoInteractions(stepMapper, flowMapper);
    }

    @Test
    void ignoresStepFromAnotherProject() throws Exception {
        when(headerMapper.selectOne(any())).thenReturn(header("PFMEA", "草稿"));
        FmeaStructure focus = focus(true);
        when(structureMapper.selectById(10L)).thenReturn(focus);
        when(structureMapper.selectList(any())).thenReturn(List.of(focus));
        when(stepMapper.selectById(77L)).thenReturn(step());
        when(flowMapper.selectById(9L)).thenReturn(flow(2L));
        when(vision.complete(anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[{"functionDesc":"压接端子与导线","requirement":"压接高度 1.8±0.1 mm"}]}
                """));

        Map<String, Object> result = service.suggestFunctions(1L, "PFMEA", 10L);

        assertTrue(result.get("warnings").toString().contains("不属于当前项目"));
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(prompt.capture());
        assertTrue(prompt.getValue().contains("【PFD 工序信息】无"));
        assertTrue(!prompt.getValue().contains("导线与端子"));
    }

    @Test
    void rejectsMissingHeaderPublishedFmeaAndForeignNode() {
        BizException missing = assertThrows(BizException.class,
                () -> service.suggestFunctions(1L, "PFMEA", 10L));
        assertEquals(404, missing.getCode());
        assertTrue(missing.getMessage().contains("PFMEA"));

        FmeaHeader header = header("PFMEA", "已发布");
        when(headerMapper.selectOne(any())).thenReturn(header);
        BizException published = assertThrows(BizException.class,
                () -> service.suggestFunctions(1L, "PFMEA", 10L));
        assertEquals(409, published.getCode());

        header.setStatus("草稿");
        BizException withoutNode = assertThrows(BizException.class,
                () -> service.suggestFunctions(1L, "PFMEA", null));
        assertTrue(withoutNode.getMessage().contains("请选择一个 FMEA 结构节点"));

        FmeaStructure foreign = node(10L, 2L, null, "过程步骤", "装配");
        when(structureMapper.selectById(10L)).thenReturn(foreign);
        BizException mismatch = assertThrows(BizException.class,
                () -> service.suggestFunctions(1L, "PFMEA", 10L));
        assertTrue(mismatch.getMessage().contains("不属于当前 FMEA"));
    }

    @Test
    void rejectsEmptyOrFullyDuplicateCandidates() throws Exception {
        when(headerMapper.selectOne(any())).thenReturn(header("PFMEA", "草稿"));
        FmeaStructure focus = focus(false);
        focus.setFunctionDesc("压接端子");
        focus.setRequirement("压接高度 1.8±0.1 mm");
        when(structureMapper.selectById(10L)).thenReturn(focus);
        when(structureMapper.selectList(any())).thenReturn(List.of(focus));
        when(vision.complete(anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[{"functionDesc":"压接端子","requirement":"压接高度 2.0 mm"}]}
                """), JsonMapper.builder().build().readTree("{\"candidates\":[]}"));

        BizException duplicate = assertThrows(BizException.class,
                () -> service.suggestFunctions(1L, "PFMEA", 10L));
        assertTrue(duplicate.getMessage().contains("重复"));

        BizException empty = assertThrows(BizException.class,
                () -> service.suggestFunctions(1L, "PFMEA", 10L));
        assertTrue(empty.getMessage().contains("没有返回功能候选"));
    }

    private FmeaHeader header(String type, String status) {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType(type);
        header.setStatus(status);
        return header;
    }

    private FmeaStructure focus(boolean withStep) {
        FmeaStructure focus = node(10L, 1L, 5L, "过程步骤", "压接");
        focus.setStepId(withStep ? 77L : null);
        focus.setSeq(2);
        return focus;
    }

    private FmeaStructure node(long id, long fmeaId, Long parentId, String nodeType, String name) {
        FmeaStructure node = new FmeaStructure();
        node.setId(id);
        node.setFmeaId(fmeaId);
        node.setParentId(parentId);
        node.setNodeType(nodeType);
        node.setName(name);
        node.setSeq(1);
        return node;
    }

    private BizProcessStep step() {
        BizProcessStep step = new BizProcessStep();
        step.setId(77L);
        step.setFlowId(9L);
        step.setStepNo("OP20");
        step.setName("端子压接");
        step.setStepType("加工");
        step.setInputDesc("导线与端子");
        step.setOutputDesc("压接组件");
        step.setKeyChar("压接高度 1.8±0.1mm");
        return step;
    }

    private BizProcessFlow flow(long projectId) {
        BizProcessFlow flow = new BizProcessFlow();
        flow.setId(9L);
        flow.setProjectId(projectId);
        return flow;
    }
}
