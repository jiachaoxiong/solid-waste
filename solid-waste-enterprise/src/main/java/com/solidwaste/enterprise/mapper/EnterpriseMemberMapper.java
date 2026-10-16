package com.solidwaste.enterprise.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.enterprise.entity.EnterpriseMember;
import org.apache.ibatis.annotations.Mapper;

/**
 * 企业成员 Mapper —— 操作 t_enterprise_member 表
 * <p>
 * <b>没有自定义 SQL</b>：成员相关的查询条件（企业二元组、用户ID、状态）都是等值比较，
 * 用 MyBatis-Plus 的 {@code LambdaQueryWrapper} 表达更安全 ——
 * 手写列名一旦与企业表改字段脱节，编译期不会报错、运行期才炸。
 * 本接口保留独立的类型（而不是在别处复用 BaseMapper），
 * 是为了让「成员」这件事只有一个入口，后续加方法（如按角色统计）也在这里。
 *
 * @see com.solidwaste.enterprise.entity.EnterpriseMember
 */
@Mapper
public interface EnterpriseMemberMapper extends BaseMapper<EnterpriseMember> {
}
