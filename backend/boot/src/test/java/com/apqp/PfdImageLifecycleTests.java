package com.apqp;

import com.apqp.common.exception.BizException;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.pfd.mapper.BizStepLinkMapper;
import com.apqp.tools.pfd.service.PfdService;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PFD 识别用图的生命周期：清除底图必须显式 SET NULL。
 *
 * <p>MyBatis-Plus 默认 {@code FieldStrategy.NOT_NULL}，{@code updateById} 会跳过 null
 * 字段——所以这里不能像旧版测试那样只看内存对象，而要断言传给 mapper 的
 * {@link LambdaUpdateWrapper} 把三个图片字段真正放进了 SET 子句（值为 null）。
 * 真实落库语义由 {@code PfdImageClearIntegrationTests} 走 H2 覆盖。</p>
 */
class PfdImageLifecycleTests {

    private final BizProcessFlowMapper flowMapper = mock(BizProcessFlowMapper.class);
    private final BizProcessStepMapper stepMapper = mock(BizProcessStepMapper.class);
    private final BizStepLinkMapper linkMapper = mock(BizStepLinkMapper.class);
    private final FmeaStructureMapper fmeaStructureMapper = mock(FmeaStructureMapper.class);
    private final CpRowMapper cpRowMapper = mock(CpRowMapper.class);
    private final ProjectLifecycleService lifecycle = mock(ProjectLifecycleService.class);
    private final ProjectAccessService access = mock(ProjectAccessService.class);
    private final Map<Long, BizProcessFlow> store = new HashMap<>();

    private final PfdService service = new PfdService(
            flowMapper, stepMapper, linkMapper, fmeaStructureMapper, cpRowMapper, lifecycle, access);

    @BeforeEach
    void wireStore() {
        when(flowMapper.selectById(any())).thenAnswer(inv -> store.get(inv.getArgument(0)));
    }

    @Test
    void clearImageExplicitlySetsAllImageColumnsToNull() {
        BizProcessFlow flow = draftWithImage(5L);
        store.put(5L, flow);

        service.clearImage(5L);

        LambdaUpdateWrapper<BizProcessFlow> update = captureUpdateWrapper();
        String sqlSet = update.getSqlSet();
        assertTrue(sqlSet.contains("image_data="), sqlSet);
        assertTrue(sqlSet.contains("image_width="), sqlSet);
        assertTrue(sqlSet.contains("image_height="), sqlSet);
        assertEquals(3, nullSetValues(update),
                "三个图片字段必须以 null 参与 SET，否则 MyBatis-Plus 会跳过，刷新后底图复活");
        verify(flowMapper, never()).updateById(any(BizProcessFlow.class));
    }

    @Test
    void withdrawFlowClearsPublishedInfoInsteadOfSkippingNulls() {
        BizProcessFlow flow = draftWithImage(7L);
        flow.setStatus("已发布");
        store.put(7L, flow);

        service.withdrawFlow(7L);

        LambdaUpdateWrapper<BizProcessFlow> update = captureUpdateWrapper();
        String sqlSet = update.getSqlSet();
        assertTrue(sqlSet.contains("status="), sqlSet);
        assertTrue(sqlSet.contains("published_at="), sqlSet);
        assertTrue(sqlSet.contains("published_by="), sqlSet);
        assertEquals(2, nullSetValues(update), "撤回必须把发布人/发布时间真正清空");
        assertTrue(update.getParamNameValuePairs().containsValue("草稿"));
    }

    @Test
    void publishedFlowKeepsImageAndRejectsClear() {
        BizProcessFlow flow = draftWithImage(6L);
        flow.setStatus("已发布");
        store.put(6L, flow);

        BizException error = assertThrows(BizException.class, () -> service.clearImage(6L));

        assertEquals("流程图已发布，请先撤回发布再改底图", error.getMessage());
        assertEquals(flow.getImageData(), service.image(6L).getImageData());
        verify(flowMapper, never()).update(any(BizProcessFlow.class), any());
        verify(flowMapper, never()).updateById(any(BizProcessFlow.class));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private LambdaUpdateWrapper<BizProcessFlow> captureUpdateWrapper() {
        ArgumentCaptor<Wrapper<BizProcessFlow>> captor =
                ArgumentCaptor.forClass((Class) Wrapper.class);
        verify(flowMapper).update(isNull(), captor.capture());
        return assertInstanceOf(LambdaUpdateWrapper.class, captor.getValue());
    }

    private long nullSetValues(LambdaUpdateWrapper<BizProcessFlow> update) {
        return update.getParamNameValuePairs().values().stream()
                .filter(Objects::isNull)
                .count();
    }

    private BizProcessFlow draftWithImage(long id) {
        BizProcessFlow flow = new BizProcessFlow();
        flow.setId(id);
        flow.setProjectId(3L);
        flow.setStatus("草稿");
        flow.setImageData("data:" + "image/png;base64,AAAA");
        flow.setImageWidth(1200);
        flow.setImageHeight(800);
        return flow;
    }
}
