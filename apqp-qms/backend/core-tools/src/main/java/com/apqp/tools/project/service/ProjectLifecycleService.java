package com.apqp.tools.project.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProjectLifecycleService {
    private final ApqpProjectMapper projectMapper;
    private final ProjectAccessService projectAccessService;

    /** 所有写入与项目删除都先锁同一行；锁必须持有到业务事务提交。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public ApqpProject lockAlive(Long projectId) {
        if (projectId == null) {
            throw new BizException("请先选择项目");
        }
        ApqpProject project = projectMapper.lockAlive(projectId);
        if (project == null) {
            throw new BizException(404, "项目不存在或已删除");
        }
        return project;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ApqpProject beginBusinessWrite(Long projectId) {
        ApqpProject project = lockAlive(projectId);
        if (projectAccessService.requiresAccessEnforcement()) {
            projectAccessService.requireWritableMember(projectId);
        }
        if (!Integer.valueOf(1).equals(project.getBusinessStarted())) {
            projectMapper.update(null, Wrappers.<ApqpProject>lambdaUpdate()
                    .eq(ApqpProject::getId, projectId)
                    .set(ApqpProject::getBusinessStarted, 1));
        }
        return project;
    }
}
