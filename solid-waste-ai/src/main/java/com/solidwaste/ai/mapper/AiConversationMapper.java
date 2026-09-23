package com.solidwaste.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.ai.entity.AiConversation;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 对话记录 Mapper
 * <p>
 * 继承 MyBatis-Plus BaseMapper，自动获得基本的 CRUD 方法。
 * 用于操作 t_ai_conversation 表，记录每次 AI 智能客服的问答历史。
 * <p>
 * @Mapper 注解标识为 MyBatis Mapper 接口，Spring Boot 启动时自动扫描并注册。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>没有任何自定义方法</b>：本模块只用到继承自 {@code BaseMapper} 的
 *       {@code insert}（在 {@code ChatServiceImpl#chat} 中落库问答记录）。
 *       如需统计类查询，应在此接口上新增方法而不是绕到别处手写 SQL。</li>
 *   <li><b>实体没有逻辑删除</b>：{@code AiConversation} 未继承 {@code BaseEntity}，
 *       因此 {@code deleteById} 等方法是<b>物理删除</b>，且查询不会自动附加条件。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：{@code AiConversation} 的 {@code createTime} 没有自动填充，
 * 若哪天需要通过 MyBatis-Plus 查询该字段，请先确认写入侧确实有值。
 *
 * @see com.solidwaste.ai.entity.AiConversation 对应的实体类
 */
@Mapper
public interface AiConversationMapper extends BaseMapper<AiConversation> {
}
