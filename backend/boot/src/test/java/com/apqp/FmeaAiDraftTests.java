package com.apqp;

import com.apqp.common.exception.BizException;
import com.apqp.tools.ai.AiVisionService;
import com.apqp.tools.fmea.dto.FmeaAiCauseRequest;
import com.apqp.tools.fmea.dto.FmeaAiDraft;
import com.apqp.tools.fmea.ApMatrix;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FmeaAiDraftTests {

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
    void parsesSevenStepPromptAndReplacesAiApWithMatrixValue() throws Exception {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType("PFMEA");
        header.setStatus("草稿");
        FmeaStructure focus = new FmeaStructure();
        focus.setId(10L);
        focus.setFmeaId(1L);
        focus.setNodeType("过程步骤");
        focus.setName("端子压接");
        focus.setFunctionDesc("压接端子与导线");
        focus.setRequirement("压接高度 1.8±0.1 mm");
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(focus);
        when(structureMapper.selectList(any())).thenReturn(List.of(focus));
        when(rowMapper.selectList(any())).thenReturn(List.of());
        when(characteristicMapper.selectList(any())).thenReturn(List.of());
        when(apMatrix.lookup(anyInt(), anyInt(), anyInt())).thenReturn("H");
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {
                  "processItem":"车规级精密电阻器",
                  "processStep":"010 激光划线工序",
                  "processStepFunction":"利用激光蚀刻电阻层精确调整阻值",
                  "workElements":[{
                    "elementName":"激光调阻机及光学系统",
                    "elementCategory":"MACHINE",
                    "elementFunction":"稳定输出激光能量并将光斑聚焦在指定坐标",
                    "failureModes":[{
                      "failureMode":"阻值调整超差",
                      "characteristics":[{
                        "code":"CC-01","charName":"电阻值精度","charType":"PRODUCT",
                        "isSpecial":true,"targetValue":"符合图纸公差要求"
                      }],
                      "failureEffects":[
                        {"effectLevel":"LINE","description":"本工位在线检测不合格","severity":5},
                        {"effectLevel":"PLANT","description":"客户SMT测试失败","severity":7},
                        {"effectLevel":"USER","description":"BMS采样精度降级","severity":8}
                      ],
                      "failureCauses":[{
                        "causeDescription":"振镜热漂移导致光斑能量衰减",
                        "preventionControls":"激光能量点检",
                        "occurrence":5,
                        "detectionControls":"在线四线制阻值全检",
                        "detection":3,
                        "actionPriority":"M",
                        "suggestedAction":"增加振镜温度漂移自动停机连锁",
                        "actionType":"预防",
                        "rationale":"热漂移会导致阻值超差"
                      }]
                    }]
                  }]
                }
                """));

        FmeaAiDraft draft = service.analyze(1L, "PFMEA", 10L);

        assertEquals(3, draft.candidates().size());
        FmeaAiDraft.Candidate candidate = draft.candidates().getFirst();
        assertEquals("H", candidate.actionPriority());
        assertEquals("激光调阻机及光学系统", candidate.workElementName());
        assertEquals("MACHINE", candidate.workElementCategory());
        assertEquals("利用激光蚀刻电阻层精确调整阻值", candidate.processStepFunction());
        assertEquals("机", candidate.causeCategory());
        assertEquals("CC/SC", candidate.characteristics().getFirst().specialSymbol());
        assertEquals("符合图纸公差要求", candidate.characteristics().getFirst().technicalRequirement());
        assertTrue(draft.candidates().stream().map(FmeaAiDraft.Candidate::effectLevel)
                .collect(java.util.stream.Collectors.toSet())
                .containsAll(List.of("LINE", "PLANT", "USER")));
        assertTrue(draft.warnings().stream().anyMatch(item -> item.contains("AP")));

        ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(system.capture(), prompt.capture());
        assertTrue(system.getValue().contains("20年"));
        assertTrue(system.getValue().contains("4M1E"));
        assertTrue(prompt.getValue().contains("S/O/D评分准则"));
        assertTrue(prompt.getValue().contains("\"workElements\""));
        assertTrue(prompt.getValue().contains("\"suggestedAction\""));
        assertTrue(prompt.getValue().contains("AIAG-VDA"));
    }

    @Test
    void localCauseDraftAcceptsTopLevelArrayAndKeepsKnownFailureContext() throws Exception {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType("PFMEA");
        header.setStatus("草稿");
        FmeaStructure focus = new FmeaStructure();
        focus.setId(10L);
        focus.setFmeaId(1L);
        focus.setNodeType("过程步骤");
        focus.setName("端子压接");
        focus.setFunctionDesc("压接端子与导线");
        FmeaRow existing = new FmeaRow();
        existing.setFmDesc("压接高度不足");
        existing.setFeDesc("下游装配松动");
        existing.setImpactScope("下工序");
        existing.setSeverity(9);
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(focus);
        when(structureMapper.selectList(any())).thenReturn(List.of(focus));
        when(rowMapper.selectList(any())).thenReturn(List.of(existing));
        when(characteristicMapper.selectList(any())).thenReturn(List.of());
        when(apMatrix.lookup(anyInt(), anyInt(), anyInt())).thenReturn("M");
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                [{
                  "causeType":"METHOD",
                  "causeDescription":"作业参数未锁定",
                  "preventionControls":"参数权限锁定",
                  "occurrence":5,
                  "detectionControls":"首件高度确认",
                  "detection":4,
                  "actionPriority":"H",
                  "suggestedOptimization":"增加参数防篡改",
                  "actionType":"预防",
                  "rationale":"参数漂移会导致高度不足"
                }]
                """));

        FmeaAiDraft draft = service.inferCauses(1L, "PFMEA",
                new FmeaAiCauseRequest(10L, "压接高度不足", null));

        assertEquals("CAUSES", draft.mode());
        assertEquals(1, draft.candidates().size());
        FmeaAiDraft.Candidate candidate = draft.candidates().getFirst();
        assertEquals("法", candidate.causeCategory());
        assertEquals("下游装配松动", candidate.effectDescription());
        assertEquals("下工序", candidate.impactScope());
        assertEquals("M", candidate.actionPriority());
    }

    @Test
    void eightFiveThreeIsHigh() {
        assertEquals("H", ApMatrix.lookup(8, 5, 3));
    }

    @Test
    void rejectsFailureModeWithoutPlantEffect() throws Exception {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType("PFMEA");
        header.setStatus("草稿");
        FmeaStructure focus = new FmeaStructure();
        focus.setId(10L);
        focus.setFmeaId(1L);
        focus.setNodeType("过程步骤");
        focus.setName("激光划线");
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(focus);
        when(structureMapper.selectList(any())).thenReturn(List.of(focus));
        when(rowMapper.selectList(any())).thenReturn(List.of());
        when(characteristicMapper.selectList(any())).thenReturn(List.of());
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"workElements":[{
                  "elementName":"激光器","elementCategory":"MACHINE","elementFunction":"输出激光",
                  "failureModes":[{
                    "failureMode":"能量不足",
                    "failureEffects":[
                      {"effectLevel":"LINE","description":"本工位返工","severity":5},
                      {"effectLevel":"USER","description":"终端失效","severity":8}
                    ],
                    "failureCauses":[{
                      "causeDescription":"功率衰减","occurrence":5,
                      "detectionControls":"能量检测","detection":3
                    }]
                  }]
                }]}
                """));

        BizException exception = assertThrows(BizException.class,
                () -> service.analyze(1L, "PFMEA", 10L));
        assertTrue(exception.getMessage().contains("LINE/PLANT/USER"));
    }
}
