package com.apqp;

import com.apqp.common.exception.BizException;
import com.apqp.tools.ai.AiVisionService;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.cp.service.StaleSourceService;
import com.apqp.tools.fmea.dto.FmeaAiConfirmRequest;
import com.apqp.tools.fmea.dto.FmeaAiControlDraft;
import com.apqp.tools.fmea.dto.FmeaAiDraft;
import com.apqp.tools.fmea.dto.FmeaAiEffectDraft;
import com.apqp.tools.fmea.dto.FmeaAiInlineLayer;
import com.apqp.tools.fmea.dto.FmeaAiInlineRequest;
import com.apqp.tools.fmea.dto.FmeaAiInlineResult;
import com.apqp.tools.fmea.dto.FmeaAiInlineWriteResult;
import com.apqp.tools.fmea.dto.FmeaAiStructureDraft;
import com.apqp.tools.fmea.entity.FmeaAction;
import com.apqp.tools.fmea.entity.FmeaCharacteristic;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaActionMapper;
import com.apqp.tools.fmea.mapper.FmeaCharacteristicLibraryMapper;
import com.apqp.tools.fmea.mapper.FmeaCharacteristicMapper;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.fmea.service.ApMatrixService;
import com.apqp.tools.fmea.service.FmeaAiService;
import com.apqp.tools.fmea.service.FmeaCompletenessService;
import com.apqp.tools.fmea.service.FmeaRootNameService;
import com.apqp.tools.fmea.service.FmeaService;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.pfd.mapper.BizStepLinkMapper;
import com.apqp.tools.product.mapper.BizProductNodeMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import tools.jackson.databind.json.JsonMapper;

/** 画布轻量 AI：生成分派、S/O/D 过滤与“回填/克隆”写入语义。 */
class FmeaAiInlineTests {

    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "unit-test");
        TableInfoHelper.initTableInfo(assistant, FmeaHeader.class);
        TableInfoHelper.initTableInfo(assistant, FmeaStructure.class);
        TableInfoHelper.initTableInfo(assistant, FmeaRow.class);
        TableInfoHelper.initTableInfo(assistant, FmeaCharacteristic.class);
        TableInfoHelper.initTableInfo(assistant, FmeaAction.class);
    }

    /* ---------------------------------------------------- FmeaAiService */

    private final AiVisionService vision = mock(AiVisionService.class);
    private final FmeaHeaderMapper aiHeaderMapper = mock(FmeaHeaderMapper.class);
    private final FmeaStructureMapper aiStructureMapper = mock(FmeaStructureMapper.class);
    private final FmeaRowMapper aiRowMapper = mock(FmeaRowMapper.class);
    private final FmeaCharacteristicMapper aiCharacteristicMapper = mock(FmeaCharacteristicMapper.class);
    private final BizProcessFlowMapper aiFlowMapper = mock(BizProcessFlowMapper.class);
    private final BizProcessStepMapper aiStepMapper = mock(BizProcessStepMapper.class);
    private final ProjectAccessService aiAccess = mock(ProjectAccessService.class);
    private final ApMatrixService aiApMatrix = mock(ApMatrixService.class);
    private final FmeaService aiFmeaService = mock(FmeaService.class);
    private final FmeaAiService aiService = new FmeaAiService(vision, aiHeaderMapper,
            aiStructureMapper, aiRowMapper, aiCharacteristicMapper, aiFlowMapper, aiStepMapper,
            aiAccess, aiApMatrix, aiFmeaService, new org.springframework.core.io.DefaultResourceLoader());

    @Test
    void dfmeaStructureInlineParsesAndDispatches() throws Exception {
        FmeaHeader header = header("DFMEA");
        FmeaStructure focus = structure(10L, "系统", "整机");
        when(aiHeaderMapper.selectOne(any())).thenReturn(header);
        when(aiStructureMapper.selectById(10L)).thenReturn(focus);
        when(aiStructureMapper.selectList(any())).thenReturn(List.of(focus));
        when(aiRowMapper.selectList(any())).thenReturn(List.of());
        when(aiCharacteristicMapper.selectList(any())).thenReturn(List.of());
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"nodes":[
                  {"name":"电阻膜层"},
                  {"name":"基体"},
                  {"name":"电阻膜层"}
                ]}
                """));
        when(aiFmeaService.applyInlineStructures(eq(1L), eq("DFMEA"), eq(10L), eq("子系统"),
                anyList())).thenReturn(new FmeaAiInlineWriteResult(2, 0, 1,
                List.of(20L, 21L), null, null, null, List.of("电阻膜层", "基体"), List.of()));

        FmeaAiInlineResult result = aiService.inline(1L, "DFMEA",
                new FmeaAiInlineRequest(10L, FmeaAiInlineLayer.STRUCTURE, "structure", null, "整机"));

        assertEquals(FmeaAiInlineLayer.STRUCTURE, result.layer());
        assertEquals(2, result.created());
        assertEquals(List.of(20L, 21L), result.structureIds());
        assertEquals("mock-model", result.model());
        assertTrue(result.messages().stream().anyMatch(item -> item.contains("重复")));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<FmeaAiStructureDraft.StructureCandidate>> captor =
                ArgumentCaptor.forClass(List.class);
        verify(aiFmeaService).applyInlineStructures(eq(1L), eq("DFMEA"), eq(10L), eq("子系统"),
                captor.capture());
        assertEquals(List.of("电阻膜层", "基体"),
                captor.getValue().stream().map(FmeaAiStructureDraft.StructureCandidate::name).toList());
    }

    @Test
    void pfmeaFailureInlineSkipsIncompleteSod() throws Exception {
        FmeaHeader header = header("PFMEA");
        FmeaStructure focus = structure(10L, "过程步骤", "020 电阻膜检验");
        focus.setFunctionDesc("检验电阻膜阻值");
        focus.setRequirement("阻值公差 ±1%");
        when(aiHeaderMapper.selectOne(any())).thenReturn(header);
        when(aiStructureMapper.selectById(10L)).thenReturn(focus);
        when(aiStructureMapper.selectList(any())).thenReturn(List.of(focus));
        when(aiRowMapper.selectList(any())).thenReturn(List.of());
        when(aiCharacteristicMapper.selectList(any())).thenReturn(List.of());
        when(aiApMatrix.lookup(anyInt(), anyInt(), anyInt())).thenReturn("H");
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"failures":[{
                  "functionDesc":"检验电阻膜阻值",
                  "failureMode":"阻值超差",
                  "failureEffects":[
                    {"effectLevel":"LINE","description":"本工位返工","severity":5},
                    {"effectLevel":"PLANT","description":"下游装配不良","severity":7},
                    {"effectLevel":"USER","description":"终端产品失效","severity":8}
                  ],
                  "failureCauses":[
                    {"causeDescription":"压力不足","occurrence":5,"detection":3},
                    {"causeDescription":"膜层厚度不均","occurrence":6}
                  ]
                }]}
                """));
        when(aiFmeaService.confirmAiDraft(eq(1L), eq("PFMEA"), any(FmeaAiConfirmRequest.class)))
                .thenReturn(Map.of("rowsCreated", 3, "rowsSkipped", 0,
                        "rowIds", List.of(100L, 101L, 102L)));

        FmeaAiInlineResult result = aiService.inline(1L, "PFMEA",
                new FmeaAiInlineRequest(10L, FmeaAiInlineLayer.FAILURE, "function", null, ""));

        assertEquals(3, result.created());
        assertEquals(3, result.skipped());
        assertEquals(List.of(100L, 101L, 102L), result.rowIds());
        assertTrue(result.messages().stream().anyMatch(item -> item.contains("S/O/D")));

        ArgumentCaptor<FmeaAiConfirmRequest> captor = ArgumentCaptor.forClass(FmeaAiConfirmRequest.class);
        verify(aiFmeaService).confirmAiDraft(eq(1L), eq("PFMEA"), captor.capture());
        assertEquals(3, captor.getValue().candidates().size());
        assertTrue(captor.getValue().candidates().stream().allMatch(candidate ->
                candidate.severity() != null && candidate.occurrence() != null
                        && candidate.detection() != null));
    }

    /* ------------------------------------------------------ FmeaService */

    private final FmeaHeaderMapper headerMapper = mock(FmeaHeaderMapper.class);
    private final FmeaStructureMapper structureMapper = mock(FmeaStructureMapper.class);
    private final FmeaRowMapper rowMapper = mock(FmeaRowMapper.class);
    private final ApMatrixService apMatrix = mock(ApMatrixService.class);
    private final ProjectLifecycleService lifecycle = mock(ProjectLifecycleService.class);
    private final StaleSourceService staleSource = mock(StaleSourceService.class);
    private final FmeaService service = new FmeaService(
            headerMapper, structureMapper, rowMapper, mock(FmeaActionMapper.class),
            mock(FmeaCharacteristicMapper.class), mock(FmeaCharacteristicLibraryMapper.class),
            apMatrix, mock(BizProcessFlowMapper.class), mock(BizProcessStepMapper.class),
            mock(BizStepLinkMapper.class), mock(BizProductNodeMapper.class),
            mock(CpRowMapper.class), staleSource, lifecycle, mock(ProjectAccessService.class),
            mock(FmeaCompletenessService.class), mock(FmeaRootNameService.class));

    @Test
    void inlineEffectsFillEmptyRowThenCloneForNextEffect() {
        FmeaHeader header = header("PFMEA");
        FmeaStructure structure = structure(10L, "过程步骤", "020 电阻膜检验");
        FmeaRow sample = row(100L, "压接高度超差", "压力不足", null, "现有探测");
        sample.setSeverity(7);
        sample.setOccurrence(4);
        sample.setDetection(3);
        sample.setSeq(1);
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(headerMapper.selectById(1L)).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(structure);
        when(rowMapper.selectById(100L)).thenReturn(sample);
        when(rowMapper.selectList(any())).thenReturn(List.of(sample));
        when(apMatrix.lookup(7, 4, 3)).thenReturn("M");
        when(apMatrix.lookup(8, 4, 3)).thenReturn("H");
        doAnswer(invocation -> {
            FmeaRow inserted = invocation.getArgument(0);
            inserted.setId(200L);
            return 1;
        }).when(rowMapper).insert(any(FmeaRow.class));

        FmeaAiInlineWriteResult result = service.applyInlineEffects(1L, "PFMEA", 10L, 100L,
                List.of(
                        new FmeaAiEffectDraft.EffectCandidate("PLANT", "下游装配不良", "下工序", 7, ""),
                        new FmeaAiEffectDraft.EffectCandidate("USER", "终端产品失效", "最终用户", 8, "")));

        assertEquals(1, result.created());
        assertEquals(1, result.filled());
        assertEquals(List.of(100L, 200L), result.rowIds());

        ArgumentCaptor<FmeaRow> updated = ArgumentCaptor.forClass(FmeaRow.class);
        verify(rowMapper).updateById(updated.capture());
        assertEquals("下游装配不良", updated.getValue().getFeDesc());
        assertEquals("M", updated.getValue().getAp());

        ArgumentCaptor<FmeaRow> inserted = ArgumentCaptor.forClass(FmeaRow.class);
        verify(rowMapper).insert(inserted.capture());
        assertEquals("终端产品失效", inserted.getValue().getFeDesc());
        assertEquals("压接高度超差", inserted.getValue().getFmDesc());
        assertEquals("压力不足", inserted.getValue().getFcDesc());
        assertEquals("AI_ASSISTED", inserted.getValue().getSource());
        assertEquals(2, inserted.getValue().getSeq());
        assertEquals("H", inserted.getValue().getAp());
        assertEquals("现有探测", inserted.getValue().getDcDesc());
    }

    @Test
    void inlineControlsFillPreventionThenCloneForNextControl() {
        FmeaHeader header = header("PFMEA");
        FmeaStructure structure = structure(10L, "过程步骤", "020 电阻膜检验");
        FmeaRow sample = row(100L, "压接高度超差", "压力不足", null, "现有探测");
        sample.setSeverity(7);
        sample.setOccurrence(4);
        sample.setDetection(3);
        sample.setSeq(1);
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(headerMapper.selectById(1L)).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(structure);
        when(rowMapper.selectById(100L)).thenReturn(sample);
        when(rowMapper.selectList(any())).thenReturn(List.of(sample));
        when(apMatrix.lookup(7, 5, 3)).thenReturn("H");
        when(apMatrix.lookup(7, 4, 3)).thenReturn("M");
        doAnswer(invocation -> {
            FmeaRow inserted = invocation.getArgument(0);
            inserted.setId(201L);
            return 1;
        }).when(rowMapper).insert(any(FmeaRow.class));

        FmeaAiInlineWriteResult result = service.applyInlineControls(1L, "PFMEA", 10L, 100L,
                FmeaAiInlineLayer.PREVENTION, List.of(
                        new FmeaAiControlDraft.ControlCandidate("压力闭环监控", 5, ""),
                        new FmeaAiControlDraft.ControlCandidate("首件确认", 4, "")));

        assertEquals(1, result.created());
        assertEquals(1, result.filled());
        assertEquals(List.of(100L, 201L), result.rowIds());

        ArgumentCaptor<FmeaRow> updated = ArgumentCaptor.forClass(FmeaRow.class);
        verify(rowMapper).updateById(updated.capture());
        assertEquals("压力闭环监控", updated.getValue().getPcDesc());
        assertEquals(5, updated.getValue().getOccurrence());
        assertEquals("H", updated.getValue().getAp());

        ArgumentCaptor<FmeaRow> inserted = ArgumentCaptor.forClass(FmeaRow.class);
        verify(rowMapper).insert(inserted.capture());
        assertEquals("首件确认", inserted.getValue().getPcDesc());
        assertEquals(4, inserted.getValue().getOccurrence());
        assertEquals("现有探测", inserted.getValue().getDcDesc());
        assertEquals("M", inserted.getValue().getAp());
    }

    @Test
    void inlineStructuresRejectsWrongHierarchy() {
        FmeaHeader header = header("DFMEA");
        FmeaStructure part = structure(10L, "零件", "电阻膜层");
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(headerMapper.selectById(1L)).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(part);

        BizException exception = assertThrows(BizException.class,
                () -> service.applyInlineStructures(1L, "DFMEA", 10L, "子系统",
                        List.of(new FmeaAiStructureDraft.StructureCandidate("子零件", null, ""))));
        assertTrue(exception.getMessage().contains("不能生成"));
    }

    /* ------------------------------------------------------------ 数据 */

    private FmeaHeader header(String type) {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType(type);
        header.setStatus("草稿");
        return header;
    }

    private FmeaStructure structure(Long id, String nodeType, String name) {
        FmeaStructure structure = new FmeaStructure();
        structure.setId(id);
        structure.setFmeaId(1L);
        structure.setNodeType(nodeType);
        structure.setName(name);
        return structure;
    }

    private FmeaRow row(Long id, String fm, String fc, String pc, String dc) {
        FmeaRow row = new FmeaRow();
        row.setId(id);
        row.setFmeaId(1L);
        row.setStructureId(10L);
        row.setFmDesc(fm);
        row.setFcDesc(fc);
        row.setPcDesc(pc);
        row.setDcDesc(dc);
        return row;
    }
}
