package com.solidwaste.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.auth.entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户Mapper
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
