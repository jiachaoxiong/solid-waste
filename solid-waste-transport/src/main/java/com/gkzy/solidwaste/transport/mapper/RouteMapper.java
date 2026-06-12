package com.gkzy.solidwaste.transport.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gkzy.solidwaste.transport.entity.TransportRoute;
import org.apache.ibatis.annotations.Mapper;

/**
 * 运输路线Mapper
 */
@Mapper
public interface RouteMapper extends BaseMapper<TransportRoute> {
}
