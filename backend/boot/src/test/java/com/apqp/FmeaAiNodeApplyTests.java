package com.apqp;

import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.cp.service.StaleSourceService;
import com.apqp.tools.fmea.dto.FmeaAiNodeApplyRequest;
import com.apqp.tools.fmea.dto.FmeaAiStructureApplyRequest;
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

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 单类型 AI 候选写成独立分析节点：只覆盖本类型字段，重复候选跳过。 */
class FmeaAiNodeApplyTests {

    /** 纯 Mockito 环境没有 Spring 初始化 MyBatis-Plus 的 lambda 元数据，手工注册一次。 */
    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "unit-test");
        TableInfoHelper.initTableInfo(assistant, FmeaStructure.class);
        TableInfoHelper.initTableInfo(assistant, FmeaRow.class);
    }

    private final FmeaHeaderMapper headerMapper = mock(FmeaHeaderMapper.class);
    private final FmeaStructureMapper structureMapper = mock(FmeaStructureMapper.class);
    private final FmeaRowMapper rowMapper = mock(FmeaRowMapper.class);
    private final FmeaActionMapper actionMapper = mock(FmeaActionMapper.class);
    private final FmeaCharacteristicMapper characteristicMapper = mock(FmeaCharacteristicMapper.class);
    private final ApMatrixService apMatrix = mock(ApMatrixService.class);
    private final ProjectAccessService access = mock(ProjectAccessService.class);
    private final ProjectLifecycleService lifecycle = mock(ProjectLifecycleService.class);
    private final StaleSourceService staleSource = mock(StaleSourceService.class);
    private final FmeaService service = new FmeaService(
            headerMapper, structureMapper, rowMapper, actionMapper, characteristicMapper,
            mock(FmeaCharacteristicLibraryMapper.class), apMatrix,
            mock(BizProcessFlowMapper.class), mock(BizProcessStepMapper.class),
            mock(BizStepLinkMapper.class), mock(BizProductNodeMapper.class),
            mock(CpRowMapper.class), staleSource, lifecycle, access,
            mock(FmeaCompletenessService.class), mock(FmeaRootNameService.class),
            org.mockito.Mockito.mock(FmeaReferenceService.class),
            org.mockito.Mockito.mock(FmeaRelationService.class));

    @Test
    void applyAiStructuresDerivesChildTypeAndSkipsDuplicates() {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType("PFMEA");
        header.setStatus("草稿");
        FmeaStructure parent = new FmeaStructure();
        parent.setId(10L);
        parent.setFmeaId(1L);
        parent.setNodeType("过程步骤");
        parent.setName("020 电阻膜检验");
        parent.setSeq(2);
        FmeaStructure existingChild = new FmeaStructure();
        existingChild.setId(11L);
        existingChild.setFmeaId(1L);
        existingChild.setParentId(10L);
        existingChild.setNodeType("工作要素");
        existingChild.setName("压接模具");
        existingChild.setSeq(3);
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(headerMapper.selectById(1L)).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(parent);
        when(structureMapper.selectList(any())).thenReturn(List.of(parent, existingChild));
        doAnswer(invocation -> {
            FmeaStructure node = invocation.getArgument(0);
            node.setId(902L);
            return 1;
        }).when(structureMapper).insert(any(FmeaStructure.class));

        Map<String, Object> result = service.applyAiStructures(1L, "PFMEA",
                new FmeaAiStructureApplyRequest(10L, List.of(
                        new FmeaAiStructureApplyRequest.Item("压接模具", "机"),
                        new FmeaAiStructureApplyRequest.Item("操作人员", "人"))));

        assertEquals(1, result.get("created"));
        assertEquals(1, result.get("skipped"));
        assertEquals("工作要素", result.get("nodeType"));
        ArgumentCaptor<FmeaStructure> captor = ArgumentCaptor.forClass(FmeaStructure.class);
        verify(structureMapper).insert(captor.capture());
        FmeaStructure saved = captor.getValue();
        assertEquals("操作人员", saved.getName());
        assertEquals("工作要素", saved.getNodeType());
        assertEquals(10L, saved.getParentId());
        assertEquals("人", saved.getWorkElementCategory());
        assertEquals(4, saved.getSeq());
    }

    @Test
    void applyAiNodesWritesIndependentNodesAndSkipsDuplicates() {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType("PFMEA");
        header.setStatus("草稿");
        FmeaStructure structure = new FmeaStructure();
        structure.setId(10L);
        structure.setFmeaId(1L);
        structure.setNodeType("过程步骤");
        structure.setName("020 电阻膜检验");
        FmeaRow existing = new FmeaRow();
        existing.setId(900L);
        existing.setStructureId(10L);
        existing.setFmDesc("压接高度超差");
        existing.setSeq(3);
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(headerMapper.selectById(1L)).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(structure);
        when(rowMapper.selectList(any())).thenReturn(List.of(existing));
        doAnswer(invocation -> {
            FmeaRow row = invocation.getArgument(0);
            row.setId(901L);
            return 1;
        }).when(rowMapper).insert(any(FmeaRow.class));

        Map<String, Object> result = service.applyAiNodes(1L, "PFMEA",
                new FmeaAiNodeApplyRequest(10L, null, "failureMode", List.of(
                        new FmeaAiNodeApplyRequest.Item("压接高度超差", null, null, null, null, null),
                        new FmeaAiNodeApplyRequest.Item("压接端子开裂", null, null, null, null, null))));

        assertEquals(1, result.get("created"));
        assertEquals(1, result.get("skipped"));
        ArgumentCaptor<FmeaRow> rowCaptor = ArgumentCaptor.forClass(FmeaRow.class);
        verify(rowMapper).insert(rowCaptor.capture());
        FmeaRow saved = rowCaptor.getValue();
        assertEquals("压接端子开裂", saved.getFmDesc());
        assertEquals(10L, saved.getStructureId());
        assertEquals(4, saved.getSeq());
        assertEquals("AI_ASSISTED", saved.getSource());
    }
}
