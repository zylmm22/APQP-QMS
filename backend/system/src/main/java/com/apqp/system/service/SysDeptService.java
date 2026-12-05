package com.apqp.system.service;

import com.apqp.common.exception.BizException;
import com.apqp.system.dto.DeptNode;
import com.apqp.system.entity.SysDept;
import com.apqp.system.entity.SysUser;
import com.apqp.system.mapper.SysDeptMapper;
import com.apqp.system.mapper.SysUserMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class SysDeptService {

    private final SysDeptMapper deptMapper;
    private final SysUserMapper userMapper;

    /**
     * 部门列表（平级）。
     *
     * <p>2026 改版：部门不再有上下级层级，原来的 parent_id / ancestors 保留在表里只为兼容历史数据，
     * 业务上不再使用。组织关系改为「部门 + 分管副总」的扁平结构。</p>
     */
    public List<DeptNode> list() {
        return deptMapper.selectList(Wrappers.<SysDept>lambdaQuery()
                        .orderByAsc(SysDept::getSortNo)
                        .orderByAsc(SysDept::getId))
                .stream()
                .map(DeptNode::new)
                .toList();
    }

    public Long save(SysDept dept) {
        if (!StringUtils.hasText(dept.getDeptName())) {
            throw new BizException("部门名称不能为空");
        }
        if (dept.getId() == null) {
            deptMapper.insert(dept);
        } else {
            // 显式 set：清空分管副总（vpUserId=null）必须真正落库
            deptMapper.update(null, Wrappers.<SysDept>lambdaUpdate()
                    .eq(SysDept::getId, dept.getId())
                    .set(SysDept::getDeptCode, dept.getDeptCode())
                    .set(SysDept::getDeptName, dept.getDeptName())
                    .set(SysDept::getLeader, dept.getLeader())
                    .set(SysDept::getPhone, dept.getPhone())
                    .set(SysDept::getVpUserId, dept.getVpUserId())
                    .set(SysDept::getVpName, dept.getVpName())
                    .set(SysDept::getSortNo, dept.getSortNo())
                    .set(SysDept::getStatus, dept.getStatus()));
        }
        return dept.getId();
    }

    @Transactional
    public void delete(Long id) {
        Long users = userMapper.selectCount(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getDeptId, id));
        if (users != null && users > 0) {
            throw new BizException("部门下仍有 " + users + " 名用户，不能删除");
        }
        long gauges = deptMapper.countGauges(id);
        if (gauges > 0) {
            throw new BizException("部门下仍有 " + gauges + " 台量具，不能删除");
        }
        long markers = deptMapper.countFloorMarkers(id);
        if (markers > 0) {
            throw new BizException("部门仍被 " + markers + " 个平面图图元引用，不能删除");
        }
        deptMapper.deleteById(id);
    }
}
