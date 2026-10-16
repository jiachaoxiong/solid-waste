package com.solidwaste.memory;

import com.solidwaste.ai.entity.AiMemoryHandover;
import com.solidwaste.ai.mapper.AiMemoryHandoverMapper;
import com.solidwaste.ai.mapper.AiMemoryMessageMapper;
import com.solidwaste.ai.memory.AiMemoryHandoverVO;
import com.solidwaste.ai.memory.AiMemoryKeys;
import com.solidwaste.ai.memory.AiMemoryTransferPort;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.enterprise.service.EnterpriseMemberService;
import com.solidwaste.enterprise.vo.EnterpriseRef;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 记忆转交端口的实现 —— 「把离职员工的上下文交给接手的人」
 * <p>
 * <b>为什么放在 server 模块</b>：本操作同时需要企业归属判定（{@link EnterpriseMemberService}，
 * enterprise 模块）与记忆表写入（{@link AiMemoryMessageMapper}，ai 模块），
 * 而这两个模块互相看不见彼此；server 模块是唯一同时依赖它们的模块
 * （与 {@code com.solidwaste.quota.AiQuotaServiceImpl} 同理）。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>操作人取自 JWT</b>：{@link CurrentUserUtil#getUserIdOrNull()}，
 *       请求体里没有"我是谁"这个字段，越权者无法伪造管理员身份。</li>
 *   <li><b>三方同企业是硬条件</b>：操作人、交出方、接收方必须同属一个
 *       {@link EnterpriseRef}。只校验"操作人是管理员"会造成跨企业泄露：A 企业管理员
 *       可以把 B 企业员工的上下文搬到自己名下，而且审计看上去一切合规。</li>
 *   <li><b>用 {@link EnterpriseMemberService#isMemberOf} 而不是
 *       {@code resolveEnterprise} 校验双方</b>：离职员工的成员记录通常已被停用，
 *       按"启用中"判定会让离职交接 —— 也就是这个功能唯一真正的使用场景 —— 永远失败。</li>
 *   <li><b>先搬数据、后写审计，同一事务</b>：转交是敏感操作，
 *       "搬了但没审计"与"审计了但没搬"都不可接受；{@code @Transactional} 让两者要么都成、要么都不成。</li>
 *   <li><b>迁移是单条 UPDATE</b>（{@link AiMemoryMessageMapper#updateConversationId}）：
 *       逐条改会在中途失败时留下"一半记忆在甲、一半在乙"的裂缝状态，
 *       上下文被腰斩且事后无从发现。</li>
 *   <li><b>0 条也是成功</b>：交出方没有记忆（新员工、从没提问过）仍写一条
 *       {@code moved_messages = 0} 的审计 —— "确实转过、只是没内容"与"没转过"必须可区分。</li>
 *   <li><b>不做内容脱敏</b>：这是既定的产品决策（同企业内交接），
 *       但意味着接收方能读到交出方问过的全部内容。审计表就是为此存在。</li>
 * </ul>
 *
 * @see AiMemoryKeys 会话ID编码规则（转交按同一规则改写，改格式必须同步改这里）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiMemoryTransferServiceImpl implements AiMemoryTransferPort {

    /** 错误提示里"交出方"的叫法，集中一处避免同一语义出现多种措辞 */
    private static final String FROM_LABEL = "交出方";

    /** 错误提示里"接收方"的叫法 */
    private static final String TO_LABEL = "接收方";

    /** 企业成员与归属判定（唯一权威入口） */
    private final EnterpriseMemberService memberService;

    /** 记忆消息表（转交的唯一写操作：整体改挂会话ID） */
    private final AiMemoryMessageMapper memoryMessageMapper;

    /** 转交审计表（只增不改） */
    private final AiMemoryHandoverMapper memoryHandoverMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiMemoryHandoverVO transferMemory(Long fromUserId, Long toUserId) {
        Long operatorUserId = CurrentUserUtil.getUserIdOrNull();
        if (operatorUserId == null || operatorUserId <= 0) {
            // 控制器上已有 @PreAuthorize，这里仍判断一次：本方法可能被定时任务/内部入口调用，
            // 端口契约要求"操作人不可缺"
            throw new BusinessException(401, "请先登录");
        }
        if (fromUserId == null || toUserId == null) {
            throw new BusinessException(400, "交出方与接收方的用户ID都不能为空");
        }
        if (fromUserId <= 0 || toUserId <= 0) {
            // 0 与负数不是合法用户ID：放过去只会拼出 "user:0" 这种谁都不属于的会话ID，
            // 搬走 0 条还写一条成功审计
            throw new BusinessException(400, "用户ID非法");
        }
        if (fromUserId.equals(toUserId)) {
            throw new BusinessException(400, "不能把记忆转交给本人");
        }

        EnterpriseRef ref = memberService.resolveEnterprise(operatorUserId);
        if (ref == null) {
            throw new BusinessException(400, "当前账号未关联任何企业，无法转交记忆");
        }
        if (!memberService.isAdmin(operatorUserId)) {
            // 403 而不是 401：已登录、也有企业，但权限不够 —— 前端应提示"请联系企业管理员"，
            // 而不是把人踢回登录页
            throw new BusinessException(403, "只有企业管理员可以转交记忆");
        }
        requireSameEnterprise(ref, fromUserId, FROM_LABEL);
        requireSameEnterprise(ref, toUserId, TO_LABEL);

        String fromConversationId = AiMemoryKeys.ofUser(fromUserId);
        String toConversationId = AiMemoryKeys.ofUser(toUserId);
        int moved = memoryMessageMapper.updateConversationId(fromConversationId, toConversationId);

        if (moved == 0) {
            log.info("AI 记忆转交：交出方 {} 没有历史记忆，仅记录审计（操作人 {}）", fromUserId, operatorUserId);
        } else {
            log.info("AI 记忆转交完成：企业({}, {}) 用户 {} -> {}，迁移 {} 条，操作人 {}",
                    ref.enterpriseType(), ref.enterpriseId(), fromUserId, toUserId, moved, operatorUserId);
        }

        AiMemoryHandover audit = new AiMemoryHandover();
        audit.setEnterpriseType(ref.enterpriseType());
        audit.setEnterpriseId(ref.enterpriseId());
        audit.setFromUserId(fromUserId);
        audit.setToUserId(toUserId);
        audit.setMovedMessages(moved);
        audit.setOperatorUserId(operatorUserId);
        // createTime 由数据库默认值填充（与配额表一致）
        memoryHandoverMapper.insert(audit);

        AiMemoryHandoverVO vo = new AiMemoryHandoverVO();
        vo.setFromUserId(fromUserId);
        vo.setToUserId(toUserId);
        vo.setMovedMessages(moved);
        return vo;
    }

    /**
     * 校验某用户属于操作人所在的企业
     *
     * @param ref    操作人的企业身份
     * @param userId 被校验的用户
     * @param label  提示用的称呼（交出方/接收方）
     * @throws BusinessException 403 —— 不属于本企业
     */
    private void requireSameEnterprise(EnterpriseRef ref, Long userId, String label) {
        if (!memberService.isMemberOf(ref, userId)) {
            throw new BusinessException(403, label + "不属于本企业，不能转交记忆");
        }
    }
}
