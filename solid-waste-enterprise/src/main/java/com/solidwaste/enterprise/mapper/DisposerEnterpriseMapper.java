package com.solidwaste.enterprise.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import org.apache.ibatis.annotations.Mapper;

/**
 * 处置企业 Mapper
 * <p>
 * 继承 MyBatis-Plus BaseMapper，自动获得基本的 CRUD 方法。
 * 用于操作 t_disposer_enterprise 表，管理固废处置企业的注册信息。
 * <p>
 * @Mapper 注解标识为 MyBatis Mapper 接口，Spring Boot 启动时自动扫描并注册。
 *
 * @see com.solidwaste.enterprise.entity.DisposerEnterprise 对应的实体类
 */
@Mapper
public interface DisposerEnterpriseMapper extends BaseMapper<DisposerEnterprise> {
}
