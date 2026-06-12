package com.gkzy.solidwaste.waste.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gkzy.solidwaste.waste.entity.WasteCategory;
import org.apache.ibatis.annotations.Mapper;

/**
 * 固废分类Mapper
 */
@Mapper
public interface WasteCategoryMapper extends BaseMapper<WasteCategory> {
}
