package com.solidwaste.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.solidwaste.ai.entity.AiMemoryHandover;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 记忆转交审计 Mapper —— 操作 t_ai_memory_handover 表
 * <p>
 * <b>没有自定义 SQL</b>：审计只有"插入一行"和"按企业/交出方查列表"两种用法，
 * 后者用 {@code LambdaQueryWrapper} 表达即可。审计记录<b>只增不改</b>，
 * 因此这里刻意不提供任何 update/delete 的便捷方法 —— 想改审计就得显式写 SQL。
 *
 * @see com.solidwaste.ai.entity.AiMemoryHandover
 */
@Mapper
public interface AiMemoryHandoverMapper extends BaseMapper<AiMemoryHandover> {
}
