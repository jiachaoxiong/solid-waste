package com.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 用量月度计量实体 —— 按「企业 + 月份」聚合的 token 消耗
 * <p>
 * <b>为什么需要它</b>：AI 对话是真实付费调用（deepseek 对话 + 阿里云 embedding）。
 * 在引入本表之前，全项目没有任何用量记录，既无法回答"哪家企业用了多少"，
 * 也无法在企业额度耗尽时把请求拦在付费调用之前。
 * <p>
 * 注意：不使用逻辑删除（计量属于统计事实，删掉一行等于凭空多出配额），故不继承 BaseEntity。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>(enterpriseType, enterpriseId) 必须成对使用</b>：产生企业与处置企业分别存放在
 *       {@code t_producer_enterprise} 与 {@code t_disposer_enterprise} 两张表，
 *       <b>id 空间彼此独立</b> —— 产生企业 1 与处置企业 1 是两家不同的企业。
 *       只用 {@code enterpriseId} 做配额键会把它们混成同一个池子。
 *       本类刻意保留字符串类型的 {@code enterpriseType}（而非枚举），因为它是数据库列的直接映射，
 *       枚举转换失败会抛异常，而脏数据不应该让计费链路整体不可用。</li>
 *   <li><b>statMonth 是 'yyyy-MM' 字符串</b>：配额按自然月结算，
 *       用 {@code LocalDate} 反而要去处理"同月不同日"的歧义。
 *       月份由应用按 Asia/Shanghai 计算，<b>不使用数据库时区</b>，
 *       否则同一套代码在 UTC 容器里会在跨月时错位一整天。</li>
 *   <li><b>累加只能走 Mapper 的单语句原子 upsert</b>，不要"先查后写"：
 *       并发下先查后写会丢失计数（两个请求都读到同一旧值再各自写回）。
 *       本类因此只作为查询结果的载体，不做任何读改写。</li>
 *   <li><b>requests 会包含未返回 usage 的调用</b>：部分 OpenAI 兼容实现（或网关异常）
 *       不返回 token 用量，此时 token 记 0 但请求数仍然 +1，
 *       这样"配额被绕过"至少能从事后数据上看出来，而不是完全静默。</li>
 *   <li><b>不继承 BaseEntity 的连带影响</b>：没有 {@code deleted}、
 *       也没有 {@code createdBy} / {@code updatedBy}，且 {@code createTime} / {@code updateTime}
 *       上没有 {@code @TableField(fill = ...)} —— 完全依赖建表时的列默认值，
 *       手工赋值或数据库默认值二者必须有一个存在。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.quota.AiQuotaPort 使用本表做配额拦截的端口
 */
@Data
@TableName("t_ai_usage_monthly")
public class AiUsageMonthly implements Serializable {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID（自增）
     * <p>
     * 本表的业务唯一键是 {@code uk_ent_month(enterprise_type, enterprise_id, stat_month)}，
     * 主键只用于定位与分页。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 企业类型（PRODUCER / DISPOSER）
     * <p>
     * 与 {@link #enterpriseId} 组成企业身份；缺了它，两张企业表的 id 会互相撞号。
     */
    private String enterpriseType;

    /**
     * 企业ID（对应类型表的 id）
     * <p>
     * <b>不是用户ID</b>：这两个都是 Long，编译器无法区分，
     * 把 userId 当 enterpriseId 写入会静默产生一条永远对不上的计量行。
     */
    private Long enterpriseId;

    /**
     * 统计月份（Asia/Shanghai，格式 'yyyy-MM'）
     */
    private String statMonth;

    /** 累计输入 token（prompt tokens） */
    private Long promptTokens;

    /** 累计输出 token（completion tokens） */
    private Long completionTokens;

    /** 累计请求次数（包含未返回 usage、token 记 0 的调用） */
    private Integer requests;

    /** 首次产生用量的时间（由数据库列默认值填充） */
    private LocalDateTime createTime;

    /** 最后一次累加的时间（由数据库 ON UPDATE 填充） */
    private LocalDateTime updateTime;
}
