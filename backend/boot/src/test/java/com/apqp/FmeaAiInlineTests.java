package com.apqp;

import com.apqp.tools.ai.AiVisionService;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.cp.service.StaleSourceService;
import com.apqp.tools.fmea.dto.FmeaAiCharacteristic;
import com.apqp.tools.fmea.dto.FmeaAiInlineLayer;
import com.apqp.tools.fmea.dto.FmeaAiInlineRequest;
import com.apqp.tools.fmea.dto.FmeaAiInlineResult;
import com.apqp.tools.fmea.dto.FmeaAiInlineWriteResult;
import com.apqp.tools.fmea.dto.FmeaAiNodeApplyRequest;
import com.apqp.tools.fmea.dto.FmeaAiProfileRequest;
import com.apqp.tools.fmea.dto.FmeaAiStructureApplyRequest;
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
import com.apqp.tools.fmea.service.FmeaReferenceService;
import com.apqp.tools.fmea.service.FmeaRelationService;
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
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 画布轻量 AI：图层分派、特性映射与“回填/克隆”写入语义。 */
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
            aiAccess, aiApMatrix, aiFmeaService, mock(FmeaReferenceService.class),
            new org.springframework.core.io.DefaultResourceLoader());

    @Test
    void inlineStructureDispatchesToStructureLayer() throws Exception {
        FmeaHeader header = header("DFMEA");
        FmeaStructure focus = structure(10L, "系统", "整机");
        arrangeAiContext(header, focus);
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[{"name":"电源子系统","category":""}]}
                """));
        when(aiFmeaService.applyAiStructures(eq(1L), eq("DFMEA"),
                any(FmeaAiStructureApplyRequest.class))).thenReturn(Map.of(
                "created", 1, "skipped", 0, "nodeIds", List.of(20L)));

        FmeaAiInlineResult result = aiService.inline(1L, "DFMEA",
                new FmeaAiInlineRequest(10L, FmeaAiInlineLayer.STRUCTURE, "structure", null, "整机"));

        assertEquals(1, result.created());
        assertEquals(List.of(20L), result.structureIds());
        assertEquals(List.of("电源子系统"), result.labels());

        ArgumentCaptor<FmeaAiStructureApplyRequest> applyCaptor =
                ArgumentCaptor.forClass(FmeaAiStructureApplyRequest.class);
        verify(aiFmeaService).applyAiStructures(eq(1L), eq("DFMEA"), applyCaptor.capture());
        assertEquals(10L, applyCaptor.getValue().parentId());
        assertEquals("电源子系统", applyCaptor.getValue().items().getFirst().name());
    }

    @Test
    void inlineFailureDispatchesToNodeLayer() throws Exception {
        FmeaHeader header = header("PFMEA");
        FmeaStructure focus = structure(10L, "过程步骤", "020 电阻膜检验");
        focus.setFunctionDesc("检验电阻膜阻值");
        arrangeAiContext(header, focus);
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[{"description":"压接高度不足"}]}
                """));
        when(aiFmeaService.applyAiInlineNodes(eq(1L), eq("PFMEA"),
                any(FmeaAiNodeApplyRequest.class))).thenReturn(new FmeaAiInlineWriteResult(
                1, 0, 0, null, null, null, List.of(100L), List.of("压接高度不足"), List.of()));

        FmeaAiInlineResult result = aiService.inline(1L, "PFMEA",
                new FmeaAiInlineRequest(10L, FmeaAiInlineLayer.FAILURE, "function", null, ""));

        assertEquals(1, result.created());
        assertEquals(List.of(100L), result.rowIds());
        assertEquals("压接高度不足", result.labels().getFirst());

        ArgumentCaptor<FmeaAiNodeApplyRequest> applyCaptor =
                ArgumentCaptor.forClass(FmeaAiNodeApplyRequest.class);
        verify(aiFmeaService).applyAiInlineNodes(eq(1L), eq("PFMEA"), applyCaptor.capture());
        assertEquals("failureMode", applyCaptor.getValue().kind());
        assertEquals("压接高度不足", applyCaptor.getValue().items().getFirst().description());
    }

    @Test
    void inlineCharacteristicMapsProfileCandidates() throws Exception {
        FmeaHeader header = header("PFMEA");
        FmeaStructure focus = structure(10L, "过程步骤", "020 电阻膜检验");
        focus.setFunctionDesc("检验电阻膜阻值");
        focus.setFunctionCategory("主要功能");
        focus.setRequirement("±1%");
        arrangeAiContext(header, focus);
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"characteristics":[{"functionDesc":"检验电阻膜阻值","code":"CC-01",
                  "charName":"阻值偏差","charType":"过程特性","targetValue":"±1%","isSpecial":false}]}
                """));
        when(aiFmeaService.applyAiProfile(eq(1L), eq("PFMEA"),
                any(FmeaAiProfileRequest.class))).thenReturn(Map.of(
                "functionApplied", false, "characteristicsCreated", 1,
                "characteristicsSkipped", 0, "characteristicIds", List.of(30L)));

        FmeaAiInlineResult result = aiService.inline(1L, "PFMEA",
                new FmeaAiInlineRequest(10L, FmeaAiInlineLayer.CHARACTERISTIC,
                        "function", null, ""));

        assertEquals(1, result.created());
        assertEquals(List.of(30L), result.characteristicIds());

        ArgumentCaptor<FmeaAiProfileRequest> captor =
                ArgumentCaptor.forClass(FmeaAiProfileRequest.class);
        verify(aiFmeaService).applyAiProfile(eq(1L), eq("PFMEA"), captor.capture());
        FmeaAiCharacteristic characteristic = captor.getValue().characteristics().getFirst();
        assertEquals("阻值偏差", characteristic.charName());
        assertEquals("±1%", characteristic.technicalRequirement());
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
            mock(FmeaCompletenessService.class), mock(FmeaRootNameService.class),
            mock(FmeaReferenceService.class), mock(FmeaRelationService.class));

    @Test
    void inlineEffectFillsEmptyRowThenClonesNextEffect() {
        FmeaHeader header = header("PFMEA");
        FmeaStructure structure = structure(10L, "过程步骤", "020 电阻膜检验");
        FmeaRow source = row(100L, "压接高度超差", "压力不足", null, "现有探测");
        source.setSeverity(7);
        source.setOccurrence(4);
        source.setDetection(3);
        source.setSeq(1);
        arrangeWriteContext(header, structure, source);
        when(apMatrix.lookup(7, 4, 3)).thenReturn("M");
        when(apMatrix.lookup(8, 4, 3)).thenReturn("H");
        doAnswer(invocation -> {
            FmeaRow inserted = invocation.getArgument(0);
            inserted.setId(200L);
            return 1;
        }).when(rowMapper).insert(any(FmeaRow.class));

        FmeaAiInlineWriteResult result = service.applyAiInlineNodes(1L, "PFMEA",
                new FmeaAiNodeApplyRequest(10L, 100L, "failureEffect", List.of(
                        new FmeaAiNodeApplyRequest.Item("下游装配不良", "下工序", 7,
                                null, null, null),
                        new FmeaAiNodeApplyRequest.Item("终端产品失效", "最终用户", 8,
                                null, null, null))));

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
        assertEquals("H", inserted.getValue().getAp());
    }

    @Test
    void inlinePreventionFillsEmptyPcThenClones() {
        FmeaHeader header = header("PFMEA");
        FmeaStructure structure = structure(10L, "过程步骤", "020 电阻膜检验");
        FmeaRow source = row(100L, "压接高度超差", "压力不足", null, "现有探测");
        source.setSeverity(7);
        source.setOccurrence(4);
        source.setDetection(3);
        source.setSeq(1);
        arrangeWriteContext(header, structure, source);
        when(apMatrix.lookup(7, 5, 3)).thenReturn("H");
        when(apMatrix.lookup(7, 4, 3)).thenReturn("M");
        doAnswer(invocation -> {
            FmeaRow inserted = invocation.getArgument(0);
            inserted.setId(201L);
            return 1;
        }).when(rowMapper).insert(any(FmeaRow.class));

        FmeaAiInlineWriteResult result = service.applyAiInlineNodes(1L, "PFMEA",
                new FmeaAiNodeApplyRequest(10L, 100L, "preventionControl", List.of(
                        new FmeaAiNodeApplyRequest.Item("压力闭环监控", null, null,
                                5, null, null),
                        new FmeaAiNodeApplyRequest.Item("首件确认", null, null,
                                4, null, null))));

        assertEquals(1, result.created());
        assertEquals(1, result.filled());
        assertEquals(List.of(100L, 201L), result.rowIds());

        ArgumentCaptor<FmeaRow> updated = ArgumentCaptor.forClass(FmeaRow.class);
        verify(rowMapper).updateById(updated.capture());
        assertEquals("压力闭环监控", updated.getValue().getPcDesc());
        assertEquals(5, updated.getValue().getOccurrence());

        ArgumentCaptor<FmeaRow> inserted = ArgumentCaptor.forClass(FmeaRow.class);
        verify(rowMapper).insert(inserted.capture());
        assertEquals("首件确认", inserted.getValue().getPcDesc());
        assertEquals("现有探测", inserted.getValue().getDcDesc());
        assertEquals("M", inserted.getValue().getAp());
    }

    /* ------------------------------------------------------------ 数据 */

    private void arrangeAiContext(FmeaHeader header, FmeaStructure focus) {
        when(aiHeaderMapper.selectOne(any())).thenReturn(header);
        when(aiStructureMapper.selectById(10L)).thenReturn(focus);
        when(aiStructureMapper.selectList(any())).thenReturn(List.of(focus));
        when(aiRowMapper.selectList(any())).thenReturn(List.of());
        when(aiCharacteristicMapper.selectList(any())).thenReturn(List.of());
    }

    private void arrangeWriteContext(FmeaHeader header, FmeaStructure structure, FmeaRow source) {
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(headerMapper.selectById(1L)).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(structure);
        when(rowMapper.selectById(100L)).thenReturn(source);
        when(rowMapper.selectList(any())).thenReturn(List.of(source));
    }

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
