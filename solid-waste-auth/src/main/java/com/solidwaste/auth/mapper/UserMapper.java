package com.solidwaste.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.auth.entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户数据访问层 —— 操作 t_user 表
 * <p>
 * 继承 MyBatis-Plus 的 {@link BaseMapper}，自动获得常用的 CRUD 方法：
 * <ul>
 *   <li>insert —— 插入记录</li>
 *   <li>selectById / selectList —— 按条件查询</li>
 *   <li>updateById —— 按主键更新</li>
 *   <li>deleteById —— 按主键删除（逻辑删除）</li>
 * </ul>
 * 配合 {@link LambdaQueryWrapper} 实现类型安全的条件查询
 *
 * @author solid-waste
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
