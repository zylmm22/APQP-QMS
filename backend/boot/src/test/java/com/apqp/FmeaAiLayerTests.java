package com.apqp;

import com.apqp.common.exception.BizException;
import com.apqp.tools.ai.AiVisionService;
import com.apqp.tools.fmea.dto.FmeaAiCharacteristicDraft;
import com.apqp.tools.fmea.dto.FmeaAiFunctionDraft;
import com.apqp.tools.fmea.dto.FmeaAiFunctionSelectionRequest;
import com.apqp.tools.fmea.dto.FmeaAiNodeDraft;
import com.apqp.tools.fmea.dto.FmeaAiNodeRequest;
import com.apqp.tools.fmea.dto.FmeaAiStructureDraft;
import com.apqp.tools.fmea.dto.FmeaAiStructureRequest;
import com.apqp.tools.fmea.entity.FmeaCharacteristic;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaCharacteristicMapper;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.fmea.service.ApMatrixService;
import com.apqp.tools.fmea.service.FmeaAiService;
import com.apqp.tools.fmea.service.FmeaReferenceService;
import com.apqp.tools.fmea.service.FmeaService;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 分步推导：功能 → 特性 → 单类型失效节点。 */
class FmeaAiLayerTests {

    private final AiVisionService vision = mock(AiVisionService.class);
    private final FmeaHeaderMapper headerMapper = mock(FmeaHeaderMapper.class);
    private final FmeaStructureMapper structureMapper = mock(FmeaStructureMapper.class);
    private final FmeaRowMapper rowMapper = mock(FmeaRowMapper.class);
    private final FmeaCharacteristicMapper characteristicMapper = mock(FmeaCharacteristicMapper.class);
    private final BizProcessFlowMapper flowMapper = mock(BizProcessFlowMapper.class);
    private final BizProcessStepMapper stepMapper = mock(BizProcessStepMapper.class);
    private final ProjectAccessService access = mock(ProjectAccessService.class);
    private final ApMatrixService apMatrix = mock(ApMatrixService.class);
    private final FmeaService fmeaService = mock(FmeaService.class);
    private final FmeaAiService service = new FmeaAiService(vision, headerMapper,
            structureMapper, rowMapper, characteristicMapper, flowMapper, stepMapper, access,
            apMatrix, fmeaService, org.mockito.Mockito.mock(FmeaReferenceService.class),
            new DefaultResourceLoader());

    @Test
    void functionLayerDeduplicatesExistingAndWarnsMissingRequirement() throws Exception {
        arrangeContext("PFMEA");
        FmeaStructure child = new FmeaStructure();
        child.setId(11L);
        child.setParentId(10L);
        child.setFmeaId(1L);
        child.setNodeType("工作要素");
        child.setName("压接模具");
        child.setFunctionDesc("固定端子");
        when(structureMapper.selectList(any())).thenReturn(List.of(focus(), child));
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"functions":[
                  {"functionDesc":"检验电阻膜阻值","functionCategory":"主要功能","requirement":"±1%"},
                  {"functionDesc":"控制压接高度","functionCategory":"主要功能","requirement":"1.8±0.1 mm"},
                  {"functionDesc":"保证拉脱力","functionCategory":"辅助功能","requirement":""}
                ]}
                """));

        FmeaAiFunctionDraft draft = service.inferFunctions(1L, "PFMEA", 10L);

        assertEquals("FUNCTIONS", draft.mode());
        assertEquals(2, draft.functions().size());
        assertEquals("控制压接高度", draft.functions().getFirst().functionDesc());
        assertTrue(draft.warnings().stream().anyMatch(item -> item.contains("重复")));
        assertTrue(draft.warnings().stream().anyMatch(item -> item.contains("可测量要求")));

        ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(system.capture(), prompt.capture());
        assertTrue(system.getValue().contains("只做功能分析"));
        assertTrue(prompt.getValue().contains("020 电阻膜检验"));
    }

    @Test
    void characteristicLayerBindsFunctionAndNormalizesSpecialSymbol() throws Exception {
        arrangeContext("PFMEA");
        FmeaCharacteristic existing = new FmeaCharacteristic();
        existing.setStructureId(10L);
        existing.setDescription("压接高度");
        existing.setSeq(1);
        when(characteristicMapper.selectList(any())).thenReturn(List.of(existing));
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"characteristics":[
                  {"functionDesc":"控制压接高度","code":"CC-01","charName":"压接高度",
                   "charType":"产品特性","isSpecial":true,"targetValue":"1.8±0.1 mm"},
                  {"functionDesc":"控制压接高度","code":"PC-01","charName":"模具磨损量",
                   "charType":"过程特性","isSpecial":false,"specialSymbol":"SC","targetValue":"≤0.02 mm"}
                ]}
                """));

        FmeaAiCharacteristicDraft draft = service.inferCharacteristics(1L, "PFMEA", 10L,
                new FmeaAiFunctionSelectionRequest(List.of(
                        new FmeaAiFunctionSelectionRequest.FunctionRef(
                                "控制压接高度", "主要功能", "1.8±0.1 mm"))));

        assertEquals(1, draft.characteristics().size());
        FmeaAiCharacteristicDraft.CharacteristicCandidate candidate =
                draft.characteristics().getFirst();
        assertEquals("控制压接高度", candidate.functionDesc());
        assertEquals("过程特性", candidate.category());
        assertNull(candidate.specialSymbol());
    }

    @Test
    void singleTypeInferenceReturnsFourIndependentFailureModes() throws Exception {
        arrangeContext("PFMEA");
        FmeaRow existing = new FmeaRow();
        existing.setId(501L);
        existing.setStructureId(10L);
        existing.setFmDesc("压接高度超差");
        when(rowMapper.selectList(any())).thenReturn(List.of(existing));
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[
                  {"description":"压接高度超差","rationale":"重复"},
                  {"description":"压接端子开裂"},
                  {"description":"压接高度不足"},
                  {"description":"压接高度过大"},
                  {"description":"端子未完全插入"},
                  {"description":"第 6 条应被截断"}
                ]}
                """));

        FmeaAiNodeDraft draft = service.inferNodes(1L, "PFMEA",
                new FmeaAiNodeRequest(10L, null, "failureMode", null));

        assertEquals("failureMode", draft.mode());
        assertEquals(4, draft.candidates().size());
        assertTrue(draft.candidates().stream()
                .noneMatch(item -> "压接高度超差".equals(item.description())));
        assertTrue(draft.warnings().stream().anyMatch(item -> item.contains("重复")));

        ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(system.capture(), anyString());
        assertTrue(system.getValue().contains("只做失效模式识别"));
        assertTrue(system.getValue().contains("4 条"));
    }

    @Test
    void singleTypeEffectNormalizesScopeAndKeepsSeverity() throws Exception {
        arrangeContext("PFMEA");
        FmeaRow source = new FmeaRow();
        source.setId(601L);
        source.setStructureId(10L);
        source.setFmDesc("压接高度超差");
        when(rowMapper.selectList(any())).thenReturn(List.of(source));
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[
                  {"description":"下游工位无法贴装","impactScope":"PLANT","severity":7,"rationale":"客户工厂停线"},
                  {"description":"终端产品开路","impactScope":"USER","severity":8,"rationale":"用户失效"}
                ]}
                """));

        FmeaAiNodeDraft draft = service.inferNodes(1L, "PFMEA",
                new FmeaAiNodeRequest(10L, 601L, "failureEffect", null));

        assertEquals(2, draft.candidates().size());
        assertEquals("下工序", draft.candidates().getFirst().impactScope());
        assertEquals(7, draft.candidates().getFirst().severity());
        assertEquals("失效模式：压接高度超差", draft.parentLabel());
    }

    @Test
    void singleTypeCauseRequiresFailureMode() {
        arrangeContext("PFMEA");

        BizException exception = assertThrows(BizException.class,
                () -> service.inferNodes(1L, "PFMEA",
                        new FmeaAiNodeRequest(10L, null, "failureCause", null)));
        assertTrue(exception.getMessage().contains("失效模式"));
    }

    @Test
    void pfmeaProcessStepInferenceSkipsExistingAndReturnsFour() throws Exception {
        arrangeContext("PFMEA");
        FmeaStructure root = new FmeaStructure();
        root.setId(10L);
        root.setFmeaId(1L);
        root.setNodeType("过程项");
        root.setName("电阻器产品的加工");
        FmeaStructure existingStep = new FmeaStructure();
        existingStep.setId(11L);
        existingStep.setFmeaId(1L);
        existingStep.setParentId(10L);
        existingStep.setNodeType("过程步骤");
        existingStep.setName("原材料进厂检验");
        when(structureMapper.selectById(10L)).thenReturn(root);
        when(structureMapper.selectList(any())).thenReturn(List.of(root, existingStep));
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[
                  {"name":"原材料进厂检验","rationale":"重复"},
                  {"name":"原材料包装入库"},
                  {"name":"电阻膜成型"},
                  {"name":"电极印刷"},
                  {"name":"阻值调阻"},
                  {"name":"第 6 道应被截断"}
                ]}
                """));

        FmeaAiStructureDraft draft = service.inferStructures(1L, "PFMEA",
                new FmeaAiStructureRequest(10L, "processStep"));

        assertEquals("processStep", draft.mode());
        assertEquals("过程步骤", draft.childNodeType());
        assertEquals(4, draft.candidates().size());
        assertTrue(draft.candidates().stream()
                .noneMatch(item -> "原材料进厂检验".equals(item.name())));
        assertTrue(draft.warnings().stream().anyMatch(item -> item.contains("重复")));

        ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(system.capture(), prompt.capture());
        assertTrue(system.getValue().contains("结构2"));
        assertTrue(prompt.getValue().contains("原材料进厂检验"));
        assertTrue(prompt.getValue().contains("原材料"));
    }

    @Test
    void pfmeaWorkElementKeeps4mCategory() throws Exception {
        arrangeContext("PFMEA");
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[
                  {"name":"压接模具","category":"MACHINE","rationale":"模具磨损影响高度"},
                  {"name":"操作人员","category":"人","rationale":"装夹手法影响一致性"},
                  {"name":"模具保养规程","category":"METHOD","rationale":"保养周期影响尺寸稳定"},
                  {"name":"车间温湿度","category":"环境","rationale":"材料回弹受湿度影响"}
                ]}
                """));

        FmeaAiStructureDraft draft = service.inferStructures(1L, "PFMEA",
                new FmeaAiStructureRequest(10L, "workElement"));

        assertEquals("工作要素", draft.childNodeType());
        assertEquals(4, draft.candidates().size());
        assertEquals("机", draft.candidates().get(0).category());
        assertEquals("人", draft.candidates().get(1).category());
        assertEquals("法", draft.candidates().get(2).category());
        assertEquals("环", draft.candidates().get(3).category());
        assertTrue(draft.candidates().get(0).rationale().contains("磨损"));
    }

    @Test
    void workElementInferenceRejectsProcessItemNode() {
        arrangeContext("PFMEA");
        FmeaStructure root = new FmeaStructure();
        root.setId(10L);
        root.setFmeaId(1L);
        root.setNodeType("过程项");
        root.setName("电阻器产品的加工");
        when(structureMapper.selectById(10L)).thenReturn(root);

        BizException exception = assertThrows(BizException.class,
                () -> service.inferStructures(1L, "PFMEA",
                        new FmeaAiStructureRequest(10L, "workElement")));
        assertTrue(exception.getMessage().contains("过程步骤"));
    }

    @Test
    void publishedFmeaIsRejected() {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType("PFMEA");
        header.setStatus("已发布");
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(focus());

        BizException exception = assertThrows(BizException.class,
                () -> service.inferFunctions(1L, "PFMEA", 10L));
        assertTrue(exception.getMessage().contains("已发布"));
    }

    private void arrangeContext(String type) {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType(type);
        header.setStatus("草稿");
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(focus());
        when(structureMapper.selectList(any())).thenReturn(List.of(focus()));
        when(rowMapper.selectList(any())).thenReturn(List.of());
        when(characteristicMapper.selectList(any())).thenReturn(List.of());
    }

    private FmeaStructure focus() {
        FmeaStructure focus = new FmeaStructure();
        focus.setId(10L);
        focus.setFmeaId(1L);
        focus.setNodeType("过程步骤");
        focus.setName("020 电阻膜检验");
        focus.setFunctionDesc("检验电阻膜阻值");
        focus.setRequirement("阻值公差 ±1%");
        return focus;
    }
}
