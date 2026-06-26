package com.gkzy.solidwaste.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gkzy.solidwaste.ai.entity.AiConversation;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 对话记录 Mapper
 */
@Mapper
public interface AiConversationMapper extends BaseMapper<AiConversation> {
}
