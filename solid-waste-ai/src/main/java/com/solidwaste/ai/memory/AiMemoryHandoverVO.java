package com.solidwaste.ai.memory;

import lombok.Data;

/**
 * 记忆转交结果
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>回显双方用户ID</b>：前端在确认框里要显示"从谁转给谁"，
 *       回显服务端实际处理的两个ID可以避免"提示与实际不一致"（例如前端传了两个ID、
 *       却因为表单状态错乱显示了别人）。</li>
 *   <li><b>{@code movedMessages} 为 0 是正常结果</b>：交出方本来就没有记忆（新员工、
 *       从没问过）也是合法转交。前端应提示"该账号没有历史记忆，已记录本次转交"，
 *       而不是报错 —— 把 0 当失败会让管理员反复点击，产生多条无意义的审计记录。</li>
 *   <li><b>不回传记忆内容</b>：转交结果只说明"搬了多少条"，
 *       内容本身属于两位当事人的对话记录，没有理由出现在管理操作的响应里。</li>
 * </ul>
 */
@Data
public class AiMemoryHandoverVO {

    /** 交出方用户ID */
    private Long fromUserId;

    /** 接收方用户ID */
    private Long toUserId;

    /** 实际迁移的记忆消息条数（0 表示交出方本来就没有记忆） */
    private Integer movedMessages;
}
