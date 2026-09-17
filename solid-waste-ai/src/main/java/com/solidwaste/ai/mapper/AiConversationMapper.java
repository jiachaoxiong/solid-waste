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
 *
 * @see com.solidwaste.ai.entity.AiConversation 对应的实体类
 */
@Mapper
public interface AiConversationMapper extends BaseMapper<AiConversation> {
}
