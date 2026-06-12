package com.gkzy.solidwaste.disposal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gkzy.solidwaste.disposal.entity.DisposalOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 处置订单Mapper
 */
@Mapper
public interface DisposalOrderMapper extends BaseMapper<DisposalOrder> {
}
