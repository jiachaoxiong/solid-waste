package com.solidwaste.ai.chat;

import com.solidwaste.ai.dto.ChatResponseVO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 流式对话的一帧事件 —— 服务端推给前端的唯一数据形态（经 SSE 序列化为 JSON）
 * <p>
 * <b>为什么不用 SSE 的 event 名区分类型，而是把类型放在 JSON 里</b>：
 * {@code event:} 行是浏览器 {@code EventSource} 的原生分发机制，但本项目的流式请求
 * 必须带 JSON 请求体（问题、会话ID）与 {@code Authorization} 头，因此前端用的是
 * {@code fetch} + 手工解析，而不是 {@code EventSource}。既然都要自己解析，
 * 把 {@code type} 放进 JSON 只需维护一套解析逻辑，也便于将来加字段而不破坏老客户端。
 * <p>
 * <b>帧序列约定（顺序不可调换）</b>
 * <ol>
 *   <li>0 ~ N 个 {@link #TYPE_DELTA}：每个增量片段一帧，{@code text} 非空；</li>
 *   <li>恰好 1 个 {@link #TYPE_DONE}：正常结束时发送，携带引用来源与会话ID。</li>
 * </ol>
 * 出错时用 {@link #TYPE_ERROR} 收尾（之后不再有 {@link #TYPE_DONE}）。
 * <p>
 * <b>⚠️ 被用户中止时三种帧都不会有</b>：客户端主动断开后连接已不可写，
 * 服务端不会、也无法再推任何一帧。前端的中止态必须由 {@code AbortController} 自行判定，
 * <b>不能靠等待 {@link #TYPE_DONE}</b>。
 * <p>
 * 注意：本类只承载"传输层"信息。回答全文、引用来源、token 用量都不在这里
 * （全文由前端把 delta 拼接而成），避免同一份内容在内存里存两遍。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatStreamEvent {

    /** 增量文本帧：{@code text} 是本次新增的一小段回答 */
    public static final String TYPE_DELTA = "delta";

    /** 结束帧：本轮回答已完整生成并落库，{@code sources} 与 {@code sessionId} 有效 */
    public static final String TYPE_DONE = "done";

    /** 错误帧：流已经开始后才失败的场景（如模型中途断连），{@code message} 为用户可读提示 */
    public static final String TYPE_ERROR = "error";

    /**
     * 帧类型，取值为 {@link #TYPE_DELTA} / {@link #TYPE_DONE} / {@link #TYPE_ERROR}
     * <p>
     * 恒为非 null。客户端遇到不认识的类型必须<b>忽略而不是报错</b>，
     * 以便服务端将来新增帧类型时老前端不炸。
     */
    private String type;

    /** 增量文本（仅 {@link #TYPE_DELTA} 帧有值，其余为 null） */
    private String text;

    /** 引用来源（仅 {@link #TYPE_DONE} 帧有值） */
    private List<ChatResponseVO.SourceVO> sources;

    /** 会话ID（仅 {@link #TYPE_DONE} 帧有值），与前端请求里的一致 */
    private String sessionId;

    /** 错误提示（仅 {@link #TYPE_ERROR} 帧有值），必须是可直接展示给用户的中文 */
    private String message;

    /**
     * 构造一个增量帧
     *
     * @param text 本次新增的文本片段
     *             <p>
     *             必须非 null 且非空：空片段没有任何意义，反而会让前端多做一次无用的
     *             响应式更新；调用方应在构造前就把空片段过滤掉。
     */
    public static ChatStreamEvent delta(String text) {
        return ChatStreamEvent.builder().type(TYPE_DELTA).text(text).build();
    }

    /**
     * 构造结束帧
     *
     * @param sessionId 会话ID，可为 null（前端未提供且服务端也没生成时）
     * @param sources   引用来源，null 会被原样序列化为 {@code null}；
     *                  调用方应传空列表而不是 null，避免前端多一条判空分支
     */
    public static ChatStreamEvent done(String sessionId, List<ChatResponseVO.SourceVO> sources) {
        return ChatStreamEvent.builder().type(TYPE_DONE).sessionId(sessionId).sources(sources).build();
    }

    /**
     * 构造错误帧
     *
     * @param message 用户可读的中文提示
     *                <p>
     *                <b>不要把异常堆栈或技术文案塞进来</b>：这一帧会被前端直接显示在气泡里，
     *                模型地址、密钥片段等信息一旦进入这里就等于泄露到了浏览器。
     */
    public static ChatStreamEvent error(String message) {
        return ChatStreamEvent.builder().type(TYPE_ERROR).message(message).build();
    }
}
