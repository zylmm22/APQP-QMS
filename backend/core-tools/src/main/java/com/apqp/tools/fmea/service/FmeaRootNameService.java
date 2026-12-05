package com.apqp.tools.fmea.service;

import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/** PFMEA 根节点跟随项目产品名称，兼容历史“过程流程图”数据。 */
@Service
@RequiredArgsConstructor
public class FmeaRootNameService {

    private final ApqpProjectMapper projectMapper;

    public String projectProductName(Long projectId) {
        ApqpProject project = projectMapper.selectById(projectId);
        if (project == null) {
            return "FMEA 分析对象";
        }
        if (StringUtils.hasText(project.getProductName())) {
            return project.getProductName().trim();
        }
        if (StringUtils.hasText(project.getName())) {
            return project.getName().trim();
        }
        return "FMEA 分析对象";
    }

    /** 只在返回对象上改名，不落库：读接口不能改写（尤其已发布的）FMEA。 */
    public void applyPfdRootNames(FmeaHeader header, List<FmeaStructure> structures) {
        if (header == null || !"PFMEA".equals(header.getFmeaType())) {
            return;
        }
        String name = projectProductName(header.getProjectId());
        structures.stream()
                .filter(node -> node.getParentId() == null && "过程项".equals(node.getNodeType()))
                .filter(node -> !name.equals(node.getName()))
                .forEach(node -> node.setName(name));
    }
}
