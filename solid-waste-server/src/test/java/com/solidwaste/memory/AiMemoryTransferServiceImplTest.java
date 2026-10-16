package com.solidwaste.memory;

import com.solidwaste.ai.entity.AiMemoryHandover;
import com.solidwaste.ai.mapper.AiMemoryHandoverMapper;
import com.solidwaste.ai.mapper.AiMemoryMessageMapper;
import com.solidwaste.ai.memory.AiMemoryHandoverVO;
import com.solidwaste.ai.memory.AiMemoryKeys;
import com.solidwaste.common.BusinessException;
import com.solidwaste.enterprise.service.EnterpriseMemberService;
import com.solidwaste.enterprise.vo.EnterpriseRef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code AiMemoryTransferServiceImpl} 单元测试 —— 记忆转交的权限、范围与审计
 * <p>
 * <b>为什么必须测这个类</b>：转交是本功能里<b>唯一能改变"这段对话属于谁"的操作</b>。
 * 它出错的形态都很安静：
 * <ul>
 *   <li>漏掉"双方必须同企业" → A 企业管理员可以把 B 企业员工的上下文搬到自己名下，
 *       审计看上去还完全合规（跨企业数据泄露）；</li>
 *   <li>会话ID拼错（例如少一次前缀） → {@code UPDATE ... WHERE conversation_id = 'user:x'}
 *       匹配不到任何行，接口照样返回成功，只是<b>一条都没搬走</b>；</li>
 *   <li>漏写审计 → "这条上下文怎么到他那儿的"永远无法回答。</li>
 * </ul>
 * 因此这里重点钉死：会话ID的构造、三类拒绝（非管理员/不同企业/转给自己）、审计内容。
 *
 * <b>身份怎么构造</b>：操作人来自 {@code CurrentUserUtil}（读 {@code SecurityContextHolder}），
 * 因此直接往上下文里放一个带 {@code ROLE_xxx} 的 Authentication —— 不 mock 静态工具类，
 * 走的是与生产相同的读取路径。
 * <p>
 * <b>没有覆盖的部分（需要集成测试）</b>：{@code @Transactional} 的<b>回滚行为</b>
 * （例如"审计写入失败时数据搬家是否一起回滚"）在纯 Mockito 环境下没有事务代理，
 * 无法验证；本类只保证两个协作者的调用关系正确。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AiMemoryTransferServiceImpl 记忆转交")
class AiMemoryTransferServiceImplTest {

    /** 操作人：企业管理员 */
    private static final long OPERATOR_ID = 5L;

    /** 交出方：离职员工 */
    private static final long FROM_ID = 8L;

    /** 接收方：接手同事 */
    private static final long TO_ID = 9L;

    /** 三家同属的企业身份（类型 + 企业ID） */
    private static final EnterpriseRef ENTERPRISE = new EnterpriseRef("PRODUCER", 3L);

    @Mock
    private EnterpriseMemberService memberService;

    @Mock
    private AiMemoryMessageMapper memoryMessageMapper;

    @Mock
    private AiMemoryHandoverMapper memoryHandoverMapper;

    private AiMemoryTransferServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AiMemoryTransferServiceImpl(memberService, memoryMessageMapper, memoryHandoverMapper);
        login(OPERATOR_ID);
    }

    @AfterEach
    void tearDown() {
        // SecurityContextHolder 是 ThreadLocal：不清理会污染同线程里的后续用例
        SecurityContextHolder.clearContext();
    }

    /** 以指定用户ID登录（principal 写法与 JwtAuthenticationFilter 一致） */
    private void login(Long userId) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                String.valueOf(userId), null, List.of(new SimpleGrantedAuthority("ROLE_PRODUCER"))));
    }

    /** 把"正常路径"的桩一次打好：操作人是本企业管理员、双方都属本企业、实际搬走 moved 条 */
    private void stubHappyPath(int moved) {
        when(memberService.resolveEnterprise(OPERATOR_ID)).thenReturn(ENTERPRISE);
        when(memberService.isAdmin(OPERATOR_ID)).thenReturn(true);
        when(memberService.isMemberOf(eq(ENTERPRISE), eq(FROM_ID))).thenReturn(true);
        when(memberService.isMemberOf(eq(ENTERPRISE), eq(TO_ID))).thenReturn(true);
        when(memoryMessageMapper.updateConversationId(anyString(), anyString())).thenReturn(moved);
    }

    @Test
    @DisplayName("正常转交：整段会话改挂到接收方，并写一条内容完整的审计")
    void shouldMoveConversationAndWriteAudit() {
        stubHappyPath(3);

        AiMemoryHandoverVO result = service.transferMemory(FROM_ID, TO_ID);

        // 1) 搬家本身：交出方 → 接收方，会话ID必须与记忆读写用的是同一套约定
        //    （少一次前缀的话 UPDATE 匹配不到任何行，接口仍会"成功"，只是 0 条）
        verify(memoryMessageMapper).updateConversationId(
                AiMemoryKeys.ofUser(FROM_ID), AiMemoryKeys.ofUser(TO_ID));

        // 2) 审计：企业、双方、条数、操作人一个都不能少
        ArgumentCaptor<AiMemoryHandover> captor = ArgumentCaptor.forClass(AiMemoryHandover.class);
        verify(memoryHandoverMapper).insert(captor.capture());
        AiMemoryHandover audit = captor.getValue();
        assertThat(audit.getEnterpriseType()).isEqualTo(ENTERPRISE.enterpriseType());
        assertThat(audit.getEnterpriseId()).isEqualTo(ENTERPRISE.enterpriseId());
        assertThat(audit.getFromUserId()).isEqualTo(FROM_ID);
        assertThat(audit.getToUserId()).isEqualTo(TO_ID);
        assertThat(audit.getMovedMessages()).isEqualTo(3);
        assertThat(audit.getOperatorUserId()).isEqualTo(OPERATOR_ID);

        // 3) 返回值：前端据此显示"已转交 N 条"
        assertThat(result.getFromUserId()).isEqualTo(FROM_ID);
        assertThat(result.getToUserId()).isEqualTo(TO_ID);
        assertThat(result.getMovedMessages()).isEqualTo(3);
    }

    @Test
    @DisplayName("交出方没有记忆 → 仍算成功，并留下 moved_messages = 0 的审计")
    void shouldRecordZeroWhenNoHistory() {
        stubHappyPath(0);

        AiMemoryHandoverVO result = service.transferMemory(FROM_ID, TO_ID);

        assertThat(result.getMovedMessages()).isZero();
        // 关键：0 条也要留痕 —— "确实转过、只是没内容"与"根本没转过"必须可区分
        ArgumentCaptor<AiMemoryHandover> captor = ArgumentCaptor.forClass(AiMemoryHandover.class);
        verify(memoryHandoverMapper).insert(captor.capture());
        assertThat(captor.getValue().getMovedMessages()).isZero();
    }

    @Test
    @DisplayName("不能把记忆转交给自己 → 400，且不碰任何数据")
    void shouldRejectSelfTransfer() {
        assertThatThrownBy(() -> service.transferMemory(FROM_ID, FROM_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("本人");

        verifyNoInteractions(memberService, memoryMessageMapper, memoryHandoverMapper);
    }

    @Test
    @DisplayName("非企业管理员 → 403，且不碰任何数据")
    void shouldRejectNonAdmin() {
        when(memberService.resolveEnterprise(OPERATOR_ID)).thenReturn(ENTERPRISE);
        when(memberService.isAdmin(OPERATOR_ID)).thenReturn(false);

        assertThatThrownBy(() -> service.transferMemory(FROM_ID, TO_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("企业管理员");

        verify(memoryMessageMapper, never()).updateConversationId(anyString(), anyString());
        // 必须写成 insert(any(AiMemoryHandover.class))：BaseMapper 同时有 insert(T) 与
        // insert(Collection<T>)，传裸 any() 编译器无法消歧，报「对 insert 的引用不明确」
        verify(memoryHandoverMapper, never())
                .insert(org.mockito.ArgumentMatchers.any(com.solidwaste.ai.entity.AiMemoryHandover.class));
    }

    @Test
    @DisplayName("操作人无所属企业 → 400，不碰任何数据")
    void shouldRejectOperatorWithoutEnterprise() {
        when(memberService.resolveEnterprise(OPERATOR_ID)).thenReturn(null);

        assertThatThrownBy(() -> service.transferMemory(FROM_ID, TO_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未关联任何企业");

        verifyNoInteractions(memoryMessageMapper, memoryHandoverMapper);
    }

    @Test
    @DisplayName("交出方不属于本企业 → 403（跨企业泄露的防线）")
    void shouldRejectFromUserOfAnotherEnterprise() {
        when(memberService.resolveEnterprise(OPERATOR_ID)).thenReturn(ENTERPRISE);
        when(memberService.isAdmin(OPERATOR_ID)).thenReturn(true);
        // 交出方是别家企业的员工：哪怕操作人是本企业管理员，也绝不能把这段上下文搬走
        when(memberService.isMemberOf(ENTERPRISE, FROM_ID)).thenReturn(false);

        assertThatThrownBy(() -> service.transferMemory(FROM_ID, TO_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("交出方");

        verifyNoInteractions(memoryMessageMapper, memoryHandoverMapper);
    }

    @Test
    @DisplayName("接收方不属于本企业 → 403（不能把记忆搬到别家企业名下）")
    void shouldRejectToUserOfAnotherEnterprise() {
        when(memberService.resolveEnterprise(OPERATOR_ID)).thenReturn(ENTERPRISE);
        when(memberService.isAdmin(OPERATOR_ID)).thenReturn(true);
        when(memberService.isMemberOf(ENTERPRISE, FROM_ID)).thenReturn(true);
        when(memberService.isMemberOf(ENTERPRISE, TO_ID)).thenReturn(false);

        assertThatThrownBy(() -> service.transferMemory(FROM_ID, TO_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("接收方");

        verifyNoInteractions(memoryMessageMapper, memoryHandoverMapper);
    }

    @Test
    @DisplayName("匿名（取不到用户ID）→ 401，不碰任何数据")
    void shouldRejectAnonymous() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> service.transferMemory(FROM_ID, TO_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请先登录");

        verifyNoInteractions(memberService, memoryMessageMapper, memoryHandoverMapper);
    }

    @Test
    @DisplayName("用户ID为空或非正数 → 400（否则会拼出谁都不属于的会话ID并「成功」搬走 0 条）")
    void shouldRejectIllegalUserIds() {
        assertThatThrownBy(() -> service.transferMemory(null, TO_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能为空");
        assertThatThrownBy(() -> service.transferMemory(FROM_ID, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能为空");
        assertThatThrownBy(() -> service.transferMemory(0L, TO_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("非法");
        assertThatThrownBy(() -> service.transferMemory(FROM_ID, -1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("非法");

        verifyNoInteractions(memberService, memoryMessageMapper, memoryHandoverMapper);
    }
}
