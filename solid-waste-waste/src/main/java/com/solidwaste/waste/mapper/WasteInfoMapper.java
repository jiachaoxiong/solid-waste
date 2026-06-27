package com.solidwaste.waste.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.waste.entity.WasteInfo;
import org.apache.ibatis.annotations.Mapper;

/**
 * 固废信息Mapper
 */
@Mapper
public interface WasteInfoMapper extends BaseMapper<WasteInfo> {
}
