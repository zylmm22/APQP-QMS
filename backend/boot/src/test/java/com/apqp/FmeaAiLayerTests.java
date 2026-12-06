package com.apqp;

import com.apqp.common.exception.BizException;
import com.apqp.tools.ai.AiVisionService;
import com.apqp.tools.fmea.dto.FmeaAiCharacteristicDraft;
import com.apqp.tools.fmea.dto.FmeaAiDraft;
import com.apqp.tools.fmea.dto.FmeaAiFailureRequest;
import com.apqp.tools.fmea.dto.FmeaAiFunctionDraft;
import com.apqp.tools.fmea.dto.FmeaAiFunctionSelectionRequest;
import com.apqp.tools.fmea.entity.FmeaCharacteristic;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaCharacteristicMapper;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.fmea.service.ApMatrixService;
import com.apqp.tools.fmea.service.FmeaAiService;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 分层推导：功能 → 特性 → 失效链。 */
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
            apMatrix, fmeaService, new DefaultResourceLoader());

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
    void pfmeaLayerExpandsThreeEffectsAndRecomputesAp() throws Exception {
        arrangeContext("PFMEA");
        when(apMatrix.lookup(anyInt(), anyInt(), anyInt())).thenReturn("H");
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"failures":[{
                  "functionDesc":"控制压接高度",
                  "failureMode":"压接高度超差",
                  "characteristicRefs":["压接高度"],
                  "failureEffects":[
                    {"effectLevel":"LINE","description":"本工位在线检测不合格","severity":5},
                    {"effectLevel":"PLANT","description":"客户贴装后阻值超差","severity":7},
                    {"effectLevel":"USER","description":"终端产品失效","severity":8}
                  ],
                  "failureCauses":[{
                    "causeType":"MACHINE","causeDescription":"伺服压力衰减",
                    "preventionControls":"压力闭环监控","occurrence":5,
                    "detectionControls":"在线测高","detection":3,
                    "actionPriority":"M","suggestedAction":"增加压力闭环校准",
                    "actionType":"预防","rationale":"压力波动导致高度不足"
                  }]
                }]}
                """));

        FmeaAiDraft draft = service.inferFailures(1L, "PFMEA", 10L,
                new FmeaAiFailureRequest(
                        List.of(new FmeaAiFunctionSelectionRequest.FunctionRef(
                                "控制压接高度", "主要功能", "1.8±0.1 mm")),
                        List.of(new FmeaAiFailureRequest.SelectedCharacteristic(
                                "控制压接高度",
                                new FmeaAiDraft.Characteristic("CC-01", "压接高度", "产品特性",
                                        "1.8±0.1 mm", true, "CC")))));

        assertEquals("FAILURES", draft.mode());
        assertEquals(3, draft.candidates().size());
        assertTrue(draft.candidates().stream().map(FmeaAiDraft.Candidate::effectLevel)
                .collect(java.util.stream.Collectors.toSet())
                .containsAll(List.of("LINE", "PLANT", "USER")));
        FmeaAiDraft.Candidate candidate = draft.candidates().getFirst();
        assertEquals(10L, candidate.structureId());
        assertNull(candidate.workElementName());
        assertEquals("控制压接高度", candidate.functionDesc());
        assertEquals("H", candidate.actionPriority());
        assertEquals("压接高度", candidate.characteristics().getFirst().charName());
        assertTrue(draft.warnings().stream().anyMatch(item -> item.contains("AP")));

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(anyString(), prompt.capture());
        assertTrue(prompt.getValue().contains("控制压接高度"));
        assertTrue(prompt.getValue().contains("压接高度"));
        assertTrue(prompt.getValue().contains("LINE"));
    }

    @Test
    void pfmeaLayerRejectsFailureModeWithoutPlantEffect() throws Exception {
        arrangeContext("PFMEA");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"failures":[{
                  "functionDesc":"控制压接高度",
                  "failureMode":"压接高度超差",
                  "failureEffects":[
                    {"effectLevel":"LINE","description":"本工位返工","severity":5},
                    {"effectLevel":"USER","description":"终端失效","severity":8}
                  ],
                  "failureCauses":[{
                    "causeDescription":"压力衰减","occurrence":5,"detection":3
                  }]
                }]}
                """));

        BizException exception = assertThrows(BizException.class,
                () -> service.inferFailures(1L, "PFMEA", 10L,
                        new FmeaAiFailureRequest(
                                List.of(new FmeaAiFunctionSelectionRequest.FunctionRef(
                                        "控制压接高度", "主要功能", "1.8±0.1 mm")),
                                List.of())));
        assertTrue(exception.getMessage().contains("LINE/PLANT/USER"));
    }

    @Test
    void dfmeaLayerAcceptsSingleEffectLevel() throws Exception {
        arrangeContext("DFMEA");
        when(apMatrix.lookup(7, 4, 4)).thenReturn("M");
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"failures":[{
                  "functionDesc":"保持阻值稳定",
                  "failureMode":"阻值漂移",
                  "failureEffects":[
                    {"effectLevel":"LINE","description":"系统输出偏差","severity":7}
                  ],
                  "failureCauses":[{
                    "causeType":"MATERIAL","causeDescription":"膜层材料老化",
                    "preventionControls":"来料检验","occurrence":4,
                    "detectionControls":"老化试验","detection":4,
                    "actionPriority":"L","suggestedAction":"增加老化筛选",
                    "actionType":"预防","rationale":"材料差异导致漂移"
                  }]
                }]}
                """));

        FmeaAiDraft draft = service.inferFailures(1L, "DFMEA", 10L,
                new FmeaAiFailureRequest(
                        List.of(new FmeaAiFunctionSelectionRequest.FunctionRef(
                                "保持阻值稳定", "主要功能", "±1%")),
                        List.of()));

        assertEquals(1, draft.candidates().size());
        assertEquals("M", draft.candidates().getFirst().actionPriority());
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
