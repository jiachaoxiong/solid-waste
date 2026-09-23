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
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>零自定义 SQL</b>：本接口没有方法声明，也没有配套的 XML 映射文件，
 *       全部能力来自 MyBatis-Plus 的 {@link BaseMapper}。因此查询条件只能通过
 *       {@code QueryWrapper} 拼装 —— 好处是编译期就能发现字段名写错（方法引用不会被重构漏掉），
 *       代价是无法表达复杂子查询，需要时应新建 XML 而不是在 Java 里堆砌字符串。</li>
 *   <li><b>逻辑删除自动生效</b>：{@link User} 继承的 {@code deleted} 字段带 {@code @TableLogic}，
 *       因此 {@code deleteById} 实际执行 {@code UPDATE ... SET deleted = 1}，
 *       而所有 select / update 都会自动追加 {@code deleted = 0}。
 *       这条规则<b>只对 MyBatis-Plus 生成的 SQL 生效</b>，手写 SQL 必须自己带上该条件。</li>
 *   <li><b>审计与时间字段自动填充</b>：{@code insert} 时会触发
 *       {@link com.solidwaste.common.handler.AuditMetaObjectHandler}，
 *       自动填充 createTime / updateTime；注册发生在无登录态场景，
 *       createdBy 会保持为 null，这是预期行为而非缺陷。</li>
 *   <li><b>使用边界</b>：当前仅 auth 模块的 {@code AuthServiceImpl} 注入本接口，
 *       其它模块需要用户信息时应通过服务接口获取，避免绕过业务规则直接改用户表。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code selectOne} 在匹配到<b>多于一条</b>记录时会抛 {@code TooManyResultsException}。
 * 表上存在唯一索引 {@code uk_username}，正常情况下用户名不会重复，因此登录查询是安全的；
 * 只有当该索引被删除或失效时，登录才会直接 500，而不是"取其中一条"。
 * <p>
 * <b>注意（逻辑删除与唯一索引的冲突）</b>：{@code uk_username} <b>只包含 username 一列</b>，
 * 不含 {@code deleted}。因此一个被逻辑删除的账号仍占用着它的用户名：
 * <ul>
 *   <li>{@code selectCount} 等查询会自动过滤 {@code deleted = 0}，看不到这条"幽灵记录"；</li>
 *   <li>于是用同名重新注册时唯一性检查能通过，但 {@code insert} 会撞唯一索引，
 *       抛 {@code DuplicateKeyException} 并被兜底处理器转成 500，而非友好的"用户名已存在"。</li>
 * </ul>
 * 若要支持"注销后重新注册同名账号"，必须把 {@code deleted} 纳入唯一索引，或改为物理删除。
 *
 * @author solid-waste
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
