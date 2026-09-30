package com.solidwaste.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 对话记录实体 —— 保存每次智能客服问答的历史记录
 * <p>
 * 每次用户通过 AI 智能客服发起对话时，系统会记录完整的问答内容、
 * 引用的知识库来源、使用的模型等信息，便于后续分析和审计。
 * <p>
 * 注意：不使用逻辑删除（对话记录永久保留），故不继承 BaseEntity。
 * 对话记录独立于知识库文档的生命周期，即使知识库被删除，历史对话仍可追溯。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>不继承 BaseEntity 的连带影响</b>：因为没有继承基类，所以既没有 {@code deleted}
 *       逻辑删除列，也没有 {@code updateTime} / {@code updatedBy} 审计列；
 *       更关键的是 {@code createTime} 上<b>没有 {@code @TableField(fill = ...)}</b>，
 *       MyBatis-Plus 的自动填充处理器不会为它赋值 —— 该字段依赖<b>数据库列默认值</b>
 *       或手工赋值，如果建表时忘了给默认值，落库后这里会一直是 null。</li>
 *   <li><b>userId = 0 表示匿名</b>：匿名接口为了满足非空约束，把未登录用户统一记成 0。
 *       这意味着<b>无法区分不同匿名访客</b>，也无法按匿名用户做画像统计，
 *       只能靠 {@code sessionId} 区分会话窗口。</li>
 *   <li><b>只写不读</b>：当前模块只通过
 *       {@code com.solidwaste.ai.chat.impl.ChatServiceImpl#chat} 做插入，
 *       没有任何对外查询接口读取本表，因此这里的数据主要用于事后审计与排查。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：{@code question} / {@code answer} / {@code sources} 三个字段都没有长度校验，
 * 超长回答是否被截断完全取决于数据库列类型（如 TEXT / LONGTEXT），
 * 变更模型或提示词导致回答变长时需同步确认列容量。
 *
 * @see com.baomidou.mybatisplus.annotation.IdType 主键自增策略
 */
@Data
@TableName("t_ai_conversation")
public class AiConversation implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID（自增）
     * <p>
     * 由数据库自增生成并回填到对象上；本表没有业务主键，所有查询都依赖它。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 用户ID（未登录用户为0）
     * <p>
     * 取值来自 JWT 身份，<b>不接受客户端传入</b>；未登录时由 Controller 统一兜底为 {@code 0L}。
     * 因此 {@code 0} 是一个「合并了所有匿名访客」的伪用户，不能当成真实用户去关联用户表。
     */
    private Long userId;

    /**
     * 会话标识（前端生成UUID，用于区分不同会话窗口和历史对话）
     * <p>
     * 前端未传或传空白串时，由 Controller 用 {@code UUID.randomUUID()} 现场生成，
     * 因此该字段落库时<b>必定非空</b>。它只是逻辑分组键，服务端不校验其归属，
     * 理论上他人拿到同一 sessionId 即可续写同一会话（多轮上下文目前并未真正落库使用）。
     */
    private String sessionId;

    /**
     * 用户提出的问题
     * <p>
     * 原文存储、未做长度截断与敏感词处理，直接作为 RAG 检索的 query。
     */
    private String question;

    /**
     * AI 生成的回答文本
     * <p>
     * 取自 LLM 首个 Generation 的输出文本；结构化引用来源不在此字段内，
     * 而是单独序列化到 {@code sources}。
     */
    private String answer;

    /**
     * 引用来源（JSON 数组格式，存储引用的知识库文档片段信息）
     * <p>
     * 由 Jackson 把 {@code ChatResponseVO.SourceVO} 列表序列化而成；
     * 序列化失败时降级写入 {@code "[]"} 而<b>不会中断对话</b>，
     * 所以「该字段为空数组」既可能是真的没检索到文档，也可能是序列化失败，两者无法从数据上区分。
     */
    private String sources;

    /**
     * 生成回答使用的 AI 模型名称（如 deepseek-flash）
     * <p>
     * 该值由 {@code ChatServiceImpl#resolveModelName()} 从<b>对话模型自身的配置</b>读取，
     * 与 {@code application.yml} 的 {@code spring.ai.openai.chat.options.model} 同源，
     * 因此换模型只需改配置，记录会随之更新。
     * <p>
     * <b>历史缺陷</b>：该字段曾是硬编码字符串 {@code deepseek-v4-flash}，
     * 与配置相互独立 —— 实测 45 条历史记录全部记着这个旧名，而请求实际使用的是
     * 配置中的 {@code deepseek-flash}，审计信息长期失真。
     * 读取失败时写入 {@code unknown}（不会伪装成某个具体模型）。
     */
    private String model;

    /**
     * 对话创建时间（由数据库自动填充）
     * <p>
     * 本类未继承 {@code BaseEntity}，字段上也没有 {@code @TableField(fill = FieldFill.INSERT)}，
     * 所以它<b>不受 MyBatis-Plus 自动填充影响</b>，完全依赖建表时的列默认值。
     */
    private LocalDateTime createTime;
}
