package com.apqp;

import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.cp.service.StaleSourceService;
import com.apqp.tools.fmea.dto.FmeaAiConfirmRequest;
import com.apqp.tools.fmea.dto.FmeaAiDraft;
import com.apqp.tools.fmea.entity.FmeaAction;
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
import com.apqp.tools.fmea.service.FmeaRootNameService;
import com.apqp.tools.fmea.service.FmeaService;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.pfd.mapper.BizStepLinkMapper;
import com.apqp.tools.product.mapper.BizProductNodeMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FmeaAiConfirmTests {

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
            mock(FmeaCompletenessService.class), mock(FmeaRootNameService.class));

    @Test
    void confirmationIgnoresClientApAndWritesCharacteristicsRowsAndActions() {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType("PFMEA");
        header.setStatus("草稿");
        FmeaStructure structure = new FmeaStructure();
        structure.setId(10L);
        structure.setFmeaId(1L);
        structure.setName("端子压接");
        structure.setFunctionDesc("现有压接功能");
        structure.setRequirement("现有压接要求");
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(headerMapper.selectById(1L)).thenReturn(header);
        when(structureMapper.selectBatchIds(any())).thenReturn(List.of(structure));
        when(structureMapper.selectList(any())).thenReturn(List.of());
        when(rowMapper.selectList(any())).thenReturn(List.of());
        when(characteristicMapper.selectList(any())).thenReturn(List.of());
        when(apMatrix.lookup(9, 4, 3)).thenReturn("H");
        doAnswer(invocation -> {
            FmeaStructure workElement = invocation.getArgument(0);
            workElement.setId(20L);
            return 1;
        }).when(structureMapper).insert(any(FmeaStructure.class));
        doAnswer(invocation -> {
            FmeaRow row = invocation.getArgument(0);
            row.setId(700L);
            return 1;
        }).when(rowMapper).insert(any(FmeaRow.class));

        FmeaAiDraft.Candidate candidate = new FmeaAiDraft.Candidate(
                10L, "激光调阻机及光学系统", "MACHINE",
                "利用激光蚀刻电阻层精确调整阻值",
                "压接端子与导线", "主要功能", "压接高度 1.8±0.1 mm",
                List.of(new FmeaAiDraft.Characteristic("CC-01", "压接高度", "过程特性",
                        "1.8±0.1 mm", true, "特殊特性")),
                "PLANT", "下工序", "下游装配松动", 9, "压接高度不足",
                "MACHINE", "机", "伺服压力衰减", "压力闭环监控", 4,
                "在线测高", 3, "L", "增加压力闭环校准", "预防", "压力波动导致高度不足");

        Map<String, Object> result = service.confirmAiDraft(1L, "PFMEA",
                new FmeaAiConfirmRequest(List.of(candidate)));

        assertEquals(1, result.get("rowsCreated"));
        assertEquals(1, result.get("characteristicsCreated"));
        assertEquals(1, result.get("actionsCreated"));
        assertEquals(1, result.get("workElementsCreated"));
        assertTrue(Boolean.TRUE.equals(result.get("functionApplied")));

        ArgumentCaptor<FmeaRow> rowCaptor = ArgumentCaptor.forClass(FmeaRow.class);
        verify(rowMapper).insert(rowCaptor.capture());
        FmeaRow saved = rowCaptor.getValue();
        assertEquals(20L, saved.getStructureId());
        assertEquals("H", saved.getAp());
        assertEquals("AI_ASSISTED", saved.getSource());
        assertEquals("机", saved.getCauseCategory());
        assertEquals("CC-01", saved.getCharNo());
        assertEquals("特殊特性", saved.getSpecialSymbol());
        assertEquals("增加压力闭环校准", saved.getActionDesc());

        ArgumentCaptor<FmeaStructure> workElementCaptor =
                ArgumentCaptor.forClass(FmeaStructure.class);
        verify(structureMapper).insert(workElementCaptor.capture());
        assertEquals("工作要素", workElementCaptor.getValue().getNodeType());
        assertEquals("机", workElementCaptor.getValue().getWorkElementCategory());

        ArgumentCaptor<FmeaAction> actionCaptor = ArgumentCaptor.forClass(FmeaAction.class);
        verify(actionMapper).insert(actionCaptor.capture());
        assertEquals("预防", actionCaptor.getValue().getActionType());
        assertEquals("增加压力闭环校准", actionCaptor.getValue().getDescription());
        verify(access).requireMember(1L);
        verify(lifecycle).beginBusinessWrite(1L);
    }
}
