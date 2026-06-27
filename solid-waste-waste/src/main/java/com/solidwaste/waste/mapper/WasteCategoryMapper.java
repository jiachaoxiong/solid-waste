package com.solidwaste.waste.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.waste.entity.WasteCategory;
import org.apache.ibatis.annotations.Mapper;

/**
 * 固废分类Mapper
 */
@Mapper
public interface WasteCategoryMapper extends BaseMapper<WasteCategory> {
}
