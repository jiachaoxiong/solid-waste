package com.solidwaste.ai.memory;

/**
 * 对话记忆的会话ID约定 —— 「记忆属于谁」的唯一编码处
 * <p>
 * <b>为什么需要这样一个类</b>：会话ID当前由 {@code ChatServiceImpl} 拼成 {@code user:<userId>}
 * （记忆<b>按人私有</b>：不拿前端传来的 sessionId 当记忆键，否则任何客户端都能读到别人的历史），
 * 而"记忆转交"又必须按同一个规则改写它。<b>两处各写一遍字符串拼接是危险耦合</b>：
 * 只要有一处改动（比如加上企业前缀 {@code ent:1:user:5}），转交就会静默地一个字节都搬不走 ——
 * 转交接口仍返回成功（0 条），而且没有任何报错。把规则集中到这里，改一处即可。
 * <p>
 * <b>兼容性约定</b>：{@code user:} 前缀一旦上线就不能随意更改 ——
 * 已经落库的 {@code t_ai_memory_message.conversation_id} 全部以它开头，
 * 改前缀等于让所有历史记忆"换了个主人"（旧记忆再也读不到）。
 * 真要改格式，必须先写数据迁移。
 */
public final class AiMemoryKeys {

    /** 按用户私有记忆的会话ID前缀 */
    public static final String USER_PREFIX = "user:";

    private AiMemoryKeys() {
        // 纯常量/纯函数工具类，不允许实例化
    }

    /**
     * 某用户的私有记忆会话ID
     *
     * @param userId 用户ID；为 null 时返回 null（调用方应先判断"是否登录"，
     *               而不是把 null 拼成字符串 {@code "user:null"} —— 那会让所有匿名访客
     *               共用同一条记忆）
     */
    public static String ofUser(Long userId) {
        return userId == null ? null : USER_PREFIX + userId;
    }

    /**
     * 从会话ID解析用户ID（转交审计与排查问题时用）
     *
     * @param conversationId 会话ID
     * @return 用户ID；不是本约定的会话ID（或格式非法）时返回 {@code null}
     */
    public static Long userIdOf(String conversationId) {
        if (conversationId == null || !conversationId.startsWith(USER_PREFIX)) {
            return null;
        }
        String raw = conversationId.substring(USER_PREFIX.length());
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
