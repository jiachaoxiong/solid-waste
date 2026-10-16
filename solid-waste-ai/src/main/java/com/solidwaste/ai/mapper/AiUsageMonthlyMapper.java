package com.solidwaste.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.ai.entity.AiUsageMonthly;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * AI 用量月度计量 Mapper —— 操作 t_ai_usage_monthly 表
 * <p>
 * 继承 MyBatis-Plus BaseMapper 获得基本 CRUD（本模块只用到 {@code selectOne} 查当月用量），
 * 另有<b>一个必须手写 SQL 的方法</b> {@link #accumulate}。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>为什么累加必须手写 SQL</b>：配额计量在高并发下是典型的「读-改-写」竞态 ——
 *       先 {@code selectOne} 拿到旧值、再 {@code updateById} 写回，两个并发请求会各自基于同一旧值相加，
 *       计数直接丢失。因此累加必须是数据库侧的单语句原子操作
 *       （{@code INSERT ... ON DUPLICATE KEY UPDATE x = x + ?}），
 *       依赖唯一键 {@code uk_ent_month} 判断"本行已存在"。用 MyBatis-Plus 的 API 无法表达这条语句。</li>
 *   <li><b>为什么用 {@code VALUES()} 而不是别名写法</b>：MySQL 8.0.20 起 {@code VALUES()} 被标记为
 *       废弃、推荐 {@code AS new} 行别名；但本工程的数据库是 <b>MySQL 5.7</b>，
 *       行别名语法在 5.7 上<b>直接报语法错误</b>。这里刻意选 5.7 兼容写法。</li>
 *   <li><b>{@code requests} 恒 +1，与 token 是否可得无关</b>：部分 OpenAI 兼容实现/网关异常时
 *       不返回 usage，此时 token 传 0 但仍要记一次请求 —— 否则"配额被绕过"会完全静默，
 *       事后连"这家企业有请求但零 token"都看不出来。</li>
 *   <li><b>没有 {@code @TableLogic}</b>：{@code AiUsageMonthly} 未继承 BaseEntity，
 *       本表也刻意不做逻辑删除（删一行 = 凭空多出配额）。因此本类的手写 SQL
 *       <b>不需要</b>像其它模块那样自行追加 {@code deleted = 0} 条件。</li>
 *   <li><b>方法返回值是受影响行数</b>：MySQL 对 {@code ON DUPLICATE KEY UPDATE} 的返回值语义特殊
 *       （插入返回 1、更新返回 2、值未变返回 0），因此<b>不要把返回值当作"成功/失败"判断</b>，
 *       它只适合做日志。真正的验证应回查当日用量行。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.quota.AiQuotaPort 调用本 Mapper 做配额拦截的端口
 */
@Mapper
public interface AiUsageMonthlyMapper extends BaseMapper<AiUsageMonthly> {

    /**
     * 原子累加某企业某月的用量（不存在则插入）
     * <p>
     * 对应 SQL 语义：{@code INSERT ... ON DUPLICATE KEY UPDATE}，
     * 命中唯一键 {@code uk_ent_month(enterprise_type, enterprise_id, stat_month)} 时累加。
     *
     * @param enterpriseType  企业类型（PRODUCER / DISPOSER）—— 与 enterpriseId 组成企业身份，
     *                        缺少它会让两张企业表的同号企业共用一个配额池
     * @param enterpriseId    企业ID（对应类型表的 id，<b>不是用户ID</b>）
     * @param statMonth       统计月份（Asia/Shanghai，'yyyy-MM'）
     * @param promptTokens    本次输入 token（无法获得时传 0，不可传负数）
     * @param completionTokens 本次输出 token（无法获得时传 0，不可传负数）
     * @return 受影响行数（MySQL 语义下 1=插入、2=更新、0=值未变化，<b>不可</b>当成功标志使用）
     */
    @Update("INSERT INTO t_ai_usage_monthly "
            + "(enterprise_type, enterprise_id, stat_month, prompt_tokens, completion_tokens, requests) "
            + "VALUES (#{enterpriseType}, #{enterpriseId}, #{statMonth}, #{promptTokens}, #{completionTokens}, 1) "
            + "ON DUPLICATE KEY UPDATE "
            + "prompt_tokens = prompt_tokens + VALUES(prompt_tokens), "
            + "completion_tokens = completion_tokens + VALUES(completion_tokens), "
            + "requests = requests + 1")
    int accumulate(@Param("enterpriseType") String enterpriseType,
                   @Param("enterpriseId") Long enterpriseId,
                   @Param("statMonth") String statMonth,
                   @Param("promptTokens") long promptTokens,
                   @Param("completionTokens") long completionTokens);
}
