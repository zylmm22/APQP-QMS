package com.apqp.tools.basedata.service;

import com.apqp.common.core.PageResult;
import com.apqp.common.exception.BizException;
import com.apqp.tools.basedata.dto.BaseDataRequest;
import com.apqp.tools.basedata.entity.BaseDataItem;
import com.apqp.tools.basedata.mapper.BaseDataItemMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class BaseDataService {

    private static final Set<String> TYPES = Set.of(
            "PRODUCT", "PROCESS_STEP", "WORK_ELEMENT",
            "FUNCTION", "FAILURE", "MEASURE",
            "DICT_CATEGORY", "DICT_ITEM", "TAG_CATEGORY", "TAG_ITEM");

    private final BaseDataItemMapper mapper;

    public PageResult<BaseDataItem> list(
            String dataType, Long parentId, String category, String keyword, long page, long size) {
        String type = normalizeType(dataType);
        long safePage = Math.max(1, page);
        long safeSize = Math.max(1, Math.min(100, size));
        var query = Wrappers.<BaseDataItem>lambdaQuery()
                .eq(BaseDataItem::getDataType, type)
                .eq(parentId != null, BaseDataItem::getParentId, parentId)
                .eq(StringUtils.hasText(category), BaseDataItem::getCategory, category);
        if (StringUtils.hasText(keyword)) {
            String needle = keyword.trim();
            query.and(wrapper -> wrapper
                    .like(BaseDataItem::getCode, needle)
                    .or().like(BaseDataItem::getName, needle)
                    .or().like(BaseDataItem::getDescription, needle)
                    .or().like(BaseDataItem::getTags, needle));
        }
        query.orderByAsc(BaseDataItem::getSortOrder)
                .orderByAsc(BaseDataItem::getCode)
                .orderByAsc(BaseDataItem::getName)
                .orderByAsc(BaseDataItem::getId);
        return PageResult.of(mapper.selectPage(new Page<>(safePage, safeSize), query));
    }

    /** 按字典分类名称返回可选项，供 FMEA 表单和基础数据页面直接使用。 */
    public List<BaseDataItem> options(String categoryName) {
        if (!StringUtils.hasText(categoryName)) {
            return List.of();
        }
        BaseDataItem category = mapper.selectOne(Wrappers.<BaseDataItem>lambdaQuery()
                .eq(BaseDataItem::getDataType, "DICT_CATEGORY")
                .eq(BaseDataItem::getName, categoryName.trim())
                .last("LIMIT 1"));
        if (category == null) {
            return List.of();
        }
        return mapper.selectList(Wrappers.<BaseDataItem>lambdaQuery()
                .eq(BaseDataItem::getDataType, "DICT_ITEM")
                .eq(BaseDataItem::getParentId, category.getId())
                .eq(BaseDataItem::getEnabled, 1)
                .orderByAsc(BaseDataItem::getSortOrder)
                .orderByAsc(BaseDataItem::getId));
    }

    @Transactional
    public Long save(Long id, BaseDataRequest request, String createdBy) {
        String type = normalizeType(request.dataType());
        BaseDataItem existing = id == null ? null : require(id);
        if (existing != null && !type.equals(existing.getDataType())) {
            throw new BizException("不能修改基础数据的类型");
        }
        if (existing != null && "DICT_CATEGORY".equals(type)
                && Integer.valueOf(1).equals(existing.getSystemLocked())) {
            throw new BizException("系统字典分类只允许查看和补充字典项，不能修改分类");
        }
        validateParent(type, request.parentId());

        String name = request.name().trim();
        ensureUniqueName(type, request.parentId(), name, id);
        String code = trimToNull(request.code());
        if (!StringUtils.hasText(code) && "PRODUCT".equals(type)) {
            code = existing == null
                    ? "PT-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
                    : existing.getCode();
        }
        ensureUniqueCode(type, code, id);
        String color = trimToNull(request.color());
        if (color != null && !color.matches("^#[0-9a-fA-F]{6}$")) {
            throw new BizException("标签颜色必须是 #RRGGBB 格式");
        }

        BaseDataItem item = existing == null ? new BaseDataItem() : existing;
        item.setDataType(type);
        item.setParentId(request.parentId());
        item.setCode(code);
        item.setName(name);
        item.setDescription(trimToNull(request.description()));
        item.setCategory(trimToNull(request.category()));
        item.setSubCategory(trimToNull(request.subCategory()));
        item.setTags(trimToNull(request.tags()));
        item.setColor(color);
        item.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        item.setEnabled(request.enabled() == null ? 1 : request.enabled());
        if (existing == null) {
            item.setSystemLocked(0);
            item.setCreatedBy(trimToNull(createdBy));
            mapper.insert(item);
        } else {
            mapper.updateById(item);
        }
        return item.getId();
    }

    @Transactional
    public void delete(Long id) {
        BaseDataItem item = require(id);
        if (Integer.valueOf(1).equals(item.getSystemLocked())) {
            throw new BizException("系统字典分类不能删除");
        }
        if ("DICT_CATEGORY".equals(item.getDataType()) || "TAG_CATEGORY".equals(item.getDataType())) {
            Long children = mapper.selectCount(Wrappers.<BaseDataItem>lambdaQuery()
                    .eq(BaseDataItem::getParentId, id));
            if (children != null && children > 0) {
                throw new BizException("该分类下仍有数据，请先处理分类下的条目");
            }
        }
        mapper.deleteById(id);
    }

    @Transactional
    public void batchDelete(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        LinkedHashSet<Long> unique = new LinkedHashSet<>(ids);
        if (unique.size() > 200) {
            throw new BizException("单次最多删除 200 条");
        }
        for (Long id : unique) {
            delete(id);
        }
    }

    private BaseDataItem require(Long id) {
        BaseDataItem item = mapper.selectById(id);
        if (item == null) {
            throw new BizException(404, "基础数据不存在");
        }
        return item;
    }

    private void validateParent(String type, Long parentId) {
        if ("DICT_ITEM".equals(type)) {
            requireCategory(parentId, "DICT_CATEGORY", "请选择字典分类");
        } else if ("TAG_ITEM".equals(type)) {
            requireCategory(parentId, "TAG_CATEGORY", "请选择标签分类");
        } else if (parentId != null) {
            throw new BizException("该数据类型不能设置上级分类");
        }
    }

    private void requireCategory(Long parentId, String expectedType, String message) {
        if (parentId == null) {
            throw new BizException(message);
        }
        BaseDataItem parent = mapper.selectById(parentId);
        if (parent == null || !expectedType.equals(parent.getDataType())) {
            throw new BizException(message);
        }
    }

    private void ensureUniqueName(String type, Long parentId, String name, Long id) {
        var query = Wrappers.<BaseDataItem>lambdaQuery()
                .eq(BaseDataItem::getDataType, type)
                .eq(BaseDataItem::getName, name)
                .ne(id != null, BaseDataItem::getId, id);
        if (parentId == null) {
            query.isNull(BaseDataItem::getParentId);
        } else {
            query.eq(BaseDataItem::getParentId, parentId);
        }
        Long count = mapper.selectCount(query);
        if (count != null && count > 0) {
            throw new BizException("同一分类下名称已存在：" + name);
        }
    }

    private void ensureUniqueCode(String type, String code, Long id) {
        if (!StringUtils.hasText(code)) {
            return;
        }
        Long count = mapper.selectCount(Wrappers.<BaseDataItem>lambdaQuery()
                .eq(BaseDataItem::getDataType, type)
                .eq(BaseDataItem::getCode, code)
                .ne(id != null, BaseDataItem::getId, id));
        if (count != null && count > 0) {
            throw new BizException("编号已存在：" + code);
        }
    }

    private String normalizeType(String dataType) {
        String type = dataType == null ? "" : dataType.trim().toUpperCase();
        if (!TYPES.contains(type)) {
            throw new BizException("不支持的基础数据类型：" + dataType);
        }
        return type;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
