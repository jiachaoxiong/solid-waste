package com.solidwaste.ai.memory;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 记忆转交请求 DTO
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>只有两个用户ID，没有企业ID</b>：操作人与其所属企业一律由服务端从 JWT 推导
 *       （见 {@link AiMemoryTransferPort}）。请求体里放企业ID就等于开放"往任意企业搬记忆"的入口。</li>
 *   <li><b>没有用户名/角色字段</b>：转交只需要"谁给谁"，多于的字段只会变成新的校验面。</li>
 *   <li><b>{@code fromUserId != toUserId} 不在此处校验</b>：它需要与"双方是否存在、是否同企业"
 *       一起判断，放在服务层才能给出一句人话的错误提示（Bean Validation 的类级约束
 *       只会返回一条拼装出来的消息，难以本地化与解释）。</li>
 * </ul>
 */
@Data
public class AiMemoryHandoverDTO {

    /**
     * 交出方用户ID（离职员工）
     * <p>
     * 不可为 null：缺失时 Bean Validation 直接拦截，不会走到服务层
     * （否则 {@code "user:null"} 这种拼接会静默生成一条谁都不属于的会话ID）。
     */
    @NotNull(message = "交出方用户ID不能为空")
    private Long fromUserId;

    /**
     * 接收方用户ID（同企业同事）
     * <p>
     * 必须与操作人属于同一家企业，且不能等于交出方。
     */
    @NotNull(message = "接收方用户ID不能为空")
    private Long toUserId;
}
