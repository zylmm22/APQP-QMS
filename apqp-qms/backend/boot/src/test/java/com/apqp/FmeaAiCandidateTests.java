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
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.product.mapper.BizProductStructureImageMapper;
import com.apqp.tools.product.entity.BizProductStructureImage;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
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
import static org.mockito.Mockito.when;

class FmeaAiCandidateTests {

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
    void productStructureRecognitionAddsProjectRootAndKeepsChildren() throws Exception {
        BizProductStructureImage image = new BizProductStructureImage();
        image.setProjectId(1L);
        image.setImageData("mock-image");
        ApqpProject project = new ApqpProject();
        project.setName("项目 A");
        project.setProductName("RMLE 电阻器");
        when(productImageMapper.selectOne(any())).thenReturn(image);
        when(projectMapper.selectById(1L)).thenReturn(project);
        when(vision.model()).thenReturn("mock-model");
        when(vision.recognize(anyString(), anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"nodes":[
                  {"name":"基体","type":"零件"},
                  {"name":"内部正电极","type":"零件"},
                  {"name":"电阻膜","type":"零件","parent":null}
                ]}
                """));

        Map<String, Object> result = service.recognizeProductStructure(1L);

        assertEquals(4, result.get("count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> nodes = (List<Map<String, Object>>) result.get("nodes");
        assertEquals("RMLE 电阻器", nodes.getFirst().get("name"));
        assertEquals("系统", nodes.getFirst().get("nodeType"));
        assertEquals(0, nodes.get(1).get("parentIndex"));
        assertEquals("零件", nodes.get(1).get("nodeType"));
    }

    @Test
    void returnsOnlyFreshValidatedCandidatesAndKeepsContextBounded() throws Exception {
        FmeaHeader header = header();
        FmeaStructure focus = focus(1L);
        FmeaRow existing = new FmeaRow();
        existing.setFmDesc("装配偏移");
        existing.setFcDesc("定位销磨损");
        when(headerMapper.selectOne(any())).thenReturn(header);
        when(structureMapper.selectById(10L)).thenReturn(focus);
        when(structureMapper.selectList(any())).thenReturn(List.of(focus));
        when(rowMapper.selectList(any())).thenReturn(List.of(existing));
        when(vision.model()).thenReturn("mock-model");
        when(vision.complete(anyString())).thenReturn(JsonMapper.builder().build().readTree("""
                {"candidates":[
                  {"feDesc":"装配不到位","fmDesc":"装配偏移","fcDesc":"定位销磨损","rationale":"重复"},
                  {"feDesc":"接触电阻增大","fmDesc":"端子压接不足","fcDesc":"压接高度偏低","pcDesc":"点检压接机","dcDesc":"首件确认","rationale":"基于装配要求"},
                  {"feDesc":"","fmDesc":"","fcDesc":"","rationale":"空行"}
                ]}
                """));

        Map<String, Object> result = service.suggestFailureCandidates(1L, "PFMEA", 10L);

        assertEquals(1, result.get("count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> candidates = (List<Map<String, Object>>) result.get("candidates");
        assertEquals("端子压接不足", candidates.getFirst().get("fmDesc"));
        assertTrue(result.get("warnings").toString().contains("重复"));

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(vision).complete(prompt.capture());
        assertTrue(prompt.getValue().contains("将电阻装配到基板"));
        assertTrue(prompt.getValue().contains("装配偏移"));
    }

    @Test
    void rejectsPublishedFmeaAndForeignStructure() {
        FmeaHeader header = header();
        when(headerMapper.selectOne(any())).thenReturn(header);

        header.setStatus("已发布");
        BizException published = assertThrows(BizException.class,
                () -> service.suggestFailureCandidates(1L, "PFMEA", 10L));
        assertEquals(409, published.getCode());

        header.setStatus("草稿");
        FmeaStructure foreign = focus(2L);
        when(structureMapper.selectById(10L)).thenReturn(foreign);
        BizException mismatch = assertThrows(BizException.class,
                () -> service.suggestFailureCandidates(1L, "PFMEA", 10L));
        assertTrue(mismatch.getMessage().contains("不属于当前 FMEA"));
    }

    private FmeaHeader header() {
        FmeaHeader header = new FmeaHeader();
        header.setId(1L);
        header.setProjectId(1L);
        header.setFmeaType("PFMEA");
        header.setStatus("草稿");
        return header;
    }

    private FmeaStructure focus(long fmeaId) {
        FmeaStructure focus = new FmeaStructure();
        focus.setId(10L);
        focus.setFmeaId(fmeaId);
        focus.setNodeType("过程步骤");
        focus.setName("装配");
        focus.setFunctionDesc("将电阻装配到基板");
        focus.setRequirement("位置准确");
        focus.setSeq(1);
        return focus;
    }
}
