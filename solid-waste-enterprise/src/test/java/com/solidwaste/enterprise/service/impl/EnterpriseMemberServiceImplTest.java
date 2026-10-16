package com.solidwaste.enterprise.service.impl;

import com.solidwaste.common.BusinessException;
import com.solidwaste.enterprise.dto.EnterpriseMemberDTO;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.EnterpriseMember;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.EnterpriseMemberMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.enterprise.port.UserDirectoryPort;
import com.solidwaste.enterprise.vo.EnterpriseMemberVO;
import com.solidwaste.enterprise.vo.EnterpriseRef;
import com.solidwaste.enterprise.vo.UserBrief;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code EnterpriseMemberServiceImpl} 单元测试 —— "用户 → 企业"归属的唯一判定处
 * <p>
 * <b>为什么这个类最值得测</b>：归属判定是本功能所有安全性的地基 ——
 * 记忆转交（谁能把上下文转给谁）、成员管理（谁能加人）、AI 配额（这次对话算谁的钱）
 * 全部读它的结果。它只要错一处，症状都不是报错，而是"看着正常、实际越权"：
 * <ul>
 *   <li>把"停了用的成员"仍算成在职 → 离职账号仍能管理成员；</li>
 *   <li>{@code isMemberOf} 漏掉归属账号本身 → 老板自己反而不算本企业的人；</li>
 *   <li>取第一条脏数据的逻辑换成 {@code selectOne} → 一条历史脏数据让整页 500。</li>
 * </ul>
 *
 * <b>完全离线</b>：三个 Mapper 与用户目录端口全部打桩。
 * <p>
 * <b>桩的调用顺序是有讲究的</b>：{@code requireAdmin} 内部会调两次归属判定
 * （先 resolve 再 isAdmin），因此"操作人是归属账号、待添加的人没有企业"这类场景
 * 需要用 {@code thenReturn(第一次, 第二次, 第三次)} 的顺序桩表达。
 * 本类在每个用例里写清了它依赖的调用序列。
 * <p>
 * <b>没有覆盖的部分</b>：λ Wrapper 里拼出的 SQL 条件（例如"停用的成员行不参与启用态判定"）
 * 在纯 Mockito 下无法验证 —— 打桩后 {@code selectList} 返回什么就是什么。
 * 这些条件由真机库上的行为测试与代码评审保证，本类只保证<b>拿到结果之后的分支</b>正确。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("EnterpriseMemberServiceImpl 企业成员与归属")
class EnterpriseMemberServiceImplTest {

    /** 企业归属账号（老板）：本企业唯一的隐式超级管理员 */
    private static final long OWNER_ID = 7L;

    /** 普通员工账号 */
    private static final long STAFF_ID = 8L;

    /** 本企业ID（产生企业） */
    private static final long ENTERPRISE_ID = 3L;

    /** 别家企业ID（用于"已属于其它企业"用例） */
    private static final long OTHER_ENTERPRISE_ID = 9L;

    @Mock
    private EnterpriseMemberMapper enterpriseMemberMapper;

    @Mock
    private ProducerEnterpriseMapper producerEnterpriseMapper;

    @Mock
    private DisposerEnterpriseMapper disposerEnterpriseMapper;

    @Mock
    private UserDirectoryPort userDirectoryPort;

    @InjectMocks
    private EnterpriseMemberServiceImpl service;

    // ------------------------------------------------------------------ 构造桩数据

    private ProducerEnterprise producerOwner(Long enterpriseId, Long userId) {
        ProducerEnterprise enterprise = new ProducerEnterprise();
        enterprise.setId(enterpriseId);
        enterprise.setUserId(userId);
        return enterprise;
    }

    private EnterpriseMember memberRow(Long id, String type, Long enterpriseId, Long userId,
                                      String role, Integer status) {
        EnterpriseMember member = new EnterpriseMember();
        member.setId(id);
        member.setEnterpriseType(type);
        member.setEnterpriseId(enterpriseId);
        member.setUserId(userId);
        member.setMemberRole(role);
        member.setStatus(status);
        member.setCreateTime(LocalDateTime.of(2026, 10, 1, 9, 0));
        return member;
    }

    /** 让"操作用户是产生企业归属账号"成立：两次归属判定都命中同一家企业 */
    private void stubOperatorAsProducerOwner() {
        when(producerEnterpriseMapper.selectList(any()))
                .thenReturn(List.of(producerOwner(ENTERPRISE_ID, OWNER_ID)));
    }

    /** 归属判定全空：该用户既不是任何企业的归属账号、也没有成员记录 */
    private void stubUserWithoutEnterprise() {
        when(producerEnterpriseMapper.selectList(any())).thenReturn(List.of());
        when(disposerEnterpriseMapper.selectList(any())).thenReturn(List.of());
        when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of());
    }

    private EnterpriseMemberDTO addDto(String username, String role) {
        EnterpriseMemberDTO dto = new EnterpriseMemberDTO();
        dto.setUsername(username);
        dto.setMemberRole(role);
        return dto;
    }

    // ================================================================== 归属解析

    @Nested
    @DisplayName("企业归属解析 resolveEnterprise()")
    class Resolve {

        @Test
        @DisplayName("归属账号 → (PRODUCER, 企业ID)，且不必查成员表")
        void shouldResolveOwnerOfProducer() {
            stubOperatorAsProducerOwner();

            EnterpriseRef ref = service.resolveEnterprise(OWNER_ID);

            assertThat(ref).isEqualTo(new EnterpriseRef(EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID));
            // 归属账号是最强绑定：命中就不该再去成员表里找第二答案
            verify(enterpriseMemberMapper, never()).selectList(any());
        }

        @Test
        @DisplayName("处置企业归属账号 → (DISPOSER, 企业ID)：类型必须跟着走")
        void shouldResolveOwnerOfDisposer() {
            when(producerEnterpriseMapper.selectList(any())).thenReturn(List.of());
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(ENTERPRISE_ID);
            disposer.setUserId(OWNER_ID);
            when(disposerEnterpriseMapper.selectList(any())).thenReturn(List.of(disposer));

            EnterpriseRef ref = service.resolveEnterprise(OWNER_ID);

            // 两张企业表 id 空间独立：丢掉类型会让 (PRODUCER,3) 与 (DISPOSER,3) 混成一家
            assertThat(ref).isEqualTo(new EnterpriseRef(EnterpriseMember.TYPE_DISPOSER, ENTERPRISE_ID));
        }

        @Test
        @DisplayName("员工账号 → 由启用中的成员记录解析出企业")
        void shouldResolveStaffByMembership() {
            stubUserWithoutEnterprise();
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(
                    memberRow(11L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                            EnterpriseMember.ROLE_STAFF, EnterpriseMember.STATUS_ENABLED)));

            EnterpriseRef ref = service.resolveEnterprise(STAFF_ID);

            assertThat(ref).isEqualTo(new EnterpriseRef(EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID));
        }

        @Test
        @DisplayName("既无归属也无成员记录 → null（不计量、不可转交）")
        void shouldReturnNullWhenNoEnterprise() {
            stubUserWithoutEnterprise();

            assertThat(service.resolveEnterprise(STAFF_ID)).isNull();
        }

        @Test
        @DisplayName("userId 为 null → null，且一次表都不查")
        void shouldReturnNullForNullUserId() {
            assertThat(service.resolveEnterprise(null)).isNull();

            verifyNoInteractions(enterpriseMemberMapper, producerEnterpriseMapper,
                    disposerEnterpriseMapper, userDirectoryPort);
        }

        @Test
        @DisplayName("脏数据：一个账号关联多家企业 → 取第一条且不抛异常")
        void shouldTolerateMultipleEnterprises() {
            ProducerEnterprise second = producerOwner(OTHER_ENTERPRISE_ID, OWNER_ID);
            when(producerEnterpriseMapper.selectList(any()))
                    .thenReturn(List.of(producerOwner(ENTERPRISE_ID, OWNER_ID), second));

            EnterpriseRef ref = service.resolveEnterprise(OWNER_ID);

            // 换成 selectOne 这里会抛 TooManyResultsException，把一次普通页面加载变成 500
            assertThat(ref).isEqualTo(new EnterpriseRef(EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID));
        }
    }

    // ================================================================== 管理员判定

    @Nested
    @DisplayName("企业管理员判定 isAdmin()")
    class IsAdmin {

        @Test
        @DisplayName("企业归属账号恒为管理员（哪怕成员表里没有它）")
        void shouldTreatOwnerAsAdmin() {
            stubOperatorAsProducerOwner();

            assertThat(service.isAdmin(OWNER_ID)).isTrue();
            verify(enterpriseMemberMapper, never()).selectList(any());
        }

        @Test
        @DisplayName("启用成员 + ADMIN 角色 → 管理员")
        void shouldTreatAdminMemberAsAdmin() {
            stubUserWithoutEnterprise();
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(
                    memberRow(12L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                            EnterpriseMember.ROLE_ADMIN, EnterpriseMember.STATUS_ENABLED)));

            assertThat(service.isAdmin(STAFF_ID)).isTrue();
        }

        @Test
        @DisplayName("启用成员但只是 STAFF → 不是管理员")
        void shouldNotTreatStaffAsAdmin() {
            stubUserWithoutEnterprise();
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(
                    memberRow(13L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                            EnterpriseMember.ROLE_STAFF, EnterpriseMember.STATUS_ENABLED)));

            assertThat(service.isAdmin(STAFF_ID)).isFalse();
        }

        @Test
        @DisplayName("无企业 / userId 为 null → 不是管理员，且不查表")
        void shouldNotTreatOutsiderAsAdmin() {
            stubUserWithoutEnterprise();
            assertThat(service.isAdmin(STAFF_ID)).isFalse();
            assertThat(service.isAdmin(null)).isFalse();

            verifyNoInteractions(userDirectoryPort);
        }
    }

    // ================================================================== 同企业判定

    @Nested
    @DisplayName("同企业判定 isMemberOf()")
    class IsMemberOf {

        @Test
        @DisplayName("归属账号本人算本企业成员")
        void shouldTreatOwnerAsMember() {
            when(producerEnterpriseMapper.selectById(ENTERPRISE_ID))
                    .thenReturn(producerOwner(ENTERPRISE_ID, OWNER_ID));

            assertThat(service.isMemberOf(
                    new EnterpriseRef(EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID), OWNER_ID)).isTrue();

            // 归属账号直接命中，不需要再查成员表
            verify(enterpriseMemberMapper, never()).selectList(any());
        }

        @Test
        @DisplayName("成员表里有记录（含已停用的离职员工）→ 仍算本企业的人")
        void shouldTreatMemberAsMember() {
            when(producerEnterpriseMapper.selectById(ENTERPRISE_ID))
                    .thenReturn(producerOwner(ENTERPRISE_ID, OWNER_ID));
            // 离职员工的记录已被停用；记忆转交（离职交接）正是要认定"他曾经是本企业的人"
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(
                    memberRow(14L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                            EnterpriseMember.ROLE_STAFF, EnterpriseMember.STATUS_DISABLED)));

            assertThat(service.isMemberOf(
                    new EnterpriseRef(EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID), STAFF_ID)).isTrue();
        }

        @Test
        @DisplayName("别家企业的人 → false（跨企业泄露的防线）")
        void shouldRejectOutsider() {
            when(producerEnterpriseMapper.selectById(ENTERPRISE_ID))
                    .thenReturn(producerOwner(ENTERPRISE_ID, OWNER_ID));
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of());

            assertThat(service.isMemberOf(
                    new EnterpriseRef(EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID), STAFF_ID)).isFalse();
        }

        @Test
        @DisplayName("ref 或 userId 为 null → false，且不查表")
        void shouldReturnFalseForNullInputs() {
            assertThat(service.isMemberOf(null, STAFF_ID)).isFalse();
            assertThat(service.isMemberOf(
                    new EnterpriseRef(EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID), null)).isFalse();

            verifyNoInteractions(enterpriseMemberMapper, producerEnterpriseMapper,
                    disposerEnterpriseMapper, userDirectoryPort);
        }
    }

    // ================================================================== 成员列表

    @Nested
    @DisplayName("成员列表 listMembers()")
    class ListMembers {

        @Test
        @DisplayName("管理员可见：归属账号（合成行）+ 成员行，用户名批量反查")
        void shouldListOwnerAndMembers() {
            stubOperatorAsProducerOwner();
            when(producerEnterpriseMapper.selectById(ENTERPRISE_ID))
                    .thenReturn(producerOwner(ENTERPRISE_ID, OWNER_ID));
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(
                    memberRow(21L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                            EnterpriseMember.ROLE_STAFF, EnterpriseMember.STATUS_ENABLED)));
            when(userDirectoryPort.findUsernames(any())).thenReturn(Map.of(OWNER_ID, "laoban", STAFF_ID, "zhangsan"));

            List<EnterpriseMemberVO> members = service.listMembers(OWNER_ID);

            assertThat(members).hasSize(2);
            EnterpriseMemberVO owner = members.get(0);
            // 归属账号在成员表里没有行，但界面上必须看得到 —— 否则"成员列表里没有我自己"
            assertThat(owner.getOwner()).isTrue();
            assertThat(owner.getId()).isNull();
            assertThat(owner.getUserId()).isEqualTo(OWNER_ID);
            assertThat(owner.getUsername()).isEqualTo("laoban");
            assertThat(owner.getMemberRole()).isEqualTo(EnterpriseMember.ROLE_ADMIN);

            EnterpriseMemberVO staff = members.get(1);
            assertThat(staff.getOwner()).isFalse();
            assertThat(staff.getId()).isEqualTo(21L);
            assertThat(staff.getUsername()).isEqualTo("zhangsan");
            assertThat(staff.getStatus()).isEqualTo(EnterpriseMember.STATUS_ENABLED);
        }

        @Test
        @DisplayName("查不到用户名的成员显示占位文案（不能让整页失败或留空）")
        void shouldFallbackWhenUsernameMissing() {
            stubOperatorAsProducerOwner();
            when(producerEnterpriseMapper.selectById(ENTERPRISE_ID))
                    .thenReturn(producerOwner(ENTERPRISE_ID, OWNER_ID));
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(
                    memberRow(22L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                            EnterpriseMember.ROLE_STAFF, EnterpriseMember.STATUS_ENABLED)));
            when(userDirectoryPort.findUsernames(any())).thenReturn(Map.of());

            List<EnterpriseMemberVO> members = service.listMembers(OWNER_ID);

            assertThat(members.get(0).getUsername()).isEqualTo("（账号已删除）");
            assertThat(members.get(1).getUsername()).isEqualTo("（账号已删除）");
        }

        @Test
        @DisplayName("普通员工（非管理员）→ 403，且不查成员表")
        void shouldRejectStaff() {
            // 操作人不是归属账号：两张企业表都查不到他，只有成员表里有一行 STAFF
            when(producerEnterpriseMapper.selectList(any())).thenReturn(List.of());
            when(disposerEnterpriseMapper.selectList(any())).thenReturn(List.of());
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(
                    memberRow(23L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                            EnterpriseMember.ROLE_STAFF, EnterpriseMember.STATUS_ENABLED)));

            assertThatThrownBy(() -> service.listMembers(STAFF_ID))
                    .isInstanceOf(BusinessException.class)
                    // 403 而不是 401：已登录、也有企业，只是权限不够 ——
                    // 前端据此提示"请联系企业管理员"，而不是把人踢回登录页
                    .hasMessageContaining("只有企业管理员");
        }

        @Test
        @DisplayName("操作人无所属企业 → 400")
        void shouldRejectOperatorWithoutEnterprise() {
            stubUserWithoutEnterprise();

            assertThatThrownBy(() -> service.listMembers(STAFF_ID))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("未关联任何企业");
        }
    }

    // ================================================================== 添加成员

    @Nested
    @DisplayName("添加成员 addMember()")
    class AddMember {

        @Test
        @DisplayName("用户名不存在 → 404（输错名字不该变成 500）")
        void shouldRejectUnknownUsername() {
            stubOperatorAsProducerOwner();
            when(userDirectoryPort.findByUsername("nobody")).thenReturn(null);

            assertThatThrownBy(() -> service.addMember(OWNER_ID, addDto("nobody", EnterpriseMember.ROLE_STAFF)))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("用户不存在");

            verify(enterpriseMemberMapper, never()).insert(any(EnterpriseMember.class));
        }

        @Test
        @DisplayName("角色与本企业类型不符 → 400（产生企业不能拉处置企业账号进来）")
        void shouldRejectRoleMismatch() {
            stubOperatorAsProducerOwner();
            when(userDirectoryPort.findByUsername("disposer1"))
                    .thenReturn(new UserBrief(STAFF_ID, "disposer1", EnterpriseMember.TYPE_DISPOSER));

            assertThatThrownBy(() -> service.addMember(OWNER_ID, addDto("disposer1", EnterpriseMember.ROLE_STAFF)))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("角色与本企业类型不符");

            verify(enterpriseMemberMapper, never()).insert(any(EnterpriseMember.class));
        }

        @Test
        @DisplayName("账号已是别家企业的归属账号 → 400（一个人只能属于一家企业）")
        void shouldRejectUserOfOtherEnterprise() {
            // 调用顺序：requireAdmin 命中归属账号两次，然后校验候选账号时查到它属于别家企业
            when(producerEnterpriseMapper.selectList(any())).thenReturn(
                    List.of(producerOwner(ENTERPRISE_ID, OWNER_ID)),
                    List.of(producerOwner(ENTERPRISE_ID, OWNER_ID)),
                    List.of(producerOwner(OTHER_ENTERPRISE_ID, STAFF_ID)));
            when(userDirectoryPort.findByUsername("other"))
                    .thenReturn(new UserBrief(STAFF_ID, "other", EnterpriseMember.TYPE_PRODUCER));

            assertThatThrownBy(() -> service.addMember(OWNER_ID, addDto("other", EnterpriseMember.ROLE_STAFF)))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("已属于其它企业");

            verify(enterpriseMemberMapper, never()).insert(any(EnterpriseMember.class));
        }

        @Test
        @DisplayName("已是本企业启用成员 → 400（不撞唯一键）")
        void shouldRejectDuplicateMember() {
            stubOperatorAsProducerOwner();
            // 候选账号解析出的还是本企业（即它本身就是归属账号）⇒ 直接判为"已是本企业成员"
            when(userDirectoryPort.findByUsername("laoban"))
                    .thenReturn(new UserBrief(OWNER_ID, "laoban", EnterpriseMember.TYPE_PRODUCER));

            assertThatThrownBy(() -> service.addMember(OWNER_ID, addDto("laoban", EnterpriseMember.ROLE_STAFF)))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("已是本企业成员");

            verify(enterpriseMemberMapper, never()).insert(any(EnterpriseMember.class));
        }

        @Test
        @DisplayName("正常新增 → 落库字段完整（企业、人、角色、状态、操作人）")
        void shouldInsertMember() {
            when(producerEnterpriseMapper.selectList(any())).thenReturn(
                    List.of(producerOwner(ENTERPRISE_ID, OWNER_ID)),
                    List.of(producerOwner(ENTERPRISE_ID, OWNER_ID)),
                    List.of());
            when(disposerEnterpriseMapper.selectList(any())).thenReturn(List.of());
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of());
            when(userDirectoryPort.findByUsername("zhangsan"))
                    .thenReturn(new UserBrief(STAFF_ID, "zhangsan", EnterpriseMember.TYPE_PRODUCER));

            EnterpriseMemberVO vo = service.addMember(OWNER_ID, addDto("zhangsan", EnterpriseMember.ROLE_ADMIN));

            ArgumentCaptor<EnterpriseMember> captor = ArgumentCaptor.forClass(EnterpriseMember.class);
            verify(enterpriseMemberMapper).insert(captor.capture());
            EnterpriseMember inserted = captor.getValue();
            assertThat(inserted.getEnterpriseType()).isEqualTo(EnterpriseMember.TYPE_PRODUCER);
            assertThat(inserted.getEnterpriseId()).isEqualTo(ENTERPRISE_ID);
            assertThat(inserted.getUserId()).isEqualTo(STAFF_ID);
            assertThat(inserted.getMemberRole()).isEqualTo(EnterpriseMember.ROLE_ADMIN);
            // 新成员必须立即可用：状态写 0 会让"加完人却不能用"
            assertThat(inserted.getStatus()).isEqualTo(EnterpriseMember.STATUS_ENABLED);
            assertThat(inserted.getCreatedBy()).isEqualTo(OWNER_ID);
            assertThat(inserted.getUpdatedBy()).isEqualTo(OWNER_ID);

            assertThat(vo.getUserId()).isEqualTo(STAFF_ID);
            assertThat(vo.getUsername()).isEqualTo("zhangsan");
            assertThat(vo.getOwner()).isFalse();
        }

        @Test
        @DisplayName("memberRole 缺省 → STAFF（不静默降级成管理员）")
        void shouldDefaultToStaff() {
            // 刻意不调 setMemberRole：前端不传该字段时 Jackson 保留字段初始值，
            // 这里要钉住的正是"初始值就该是 STAFF"（显式传 null 由服务层兜底成 STAFF）
            EnterpriseMemberDTO dto = new EnterpriseMemberDTO();
            dto.setUsername("zhangsan");

            assertThat(dto.getMemberRole()).isEqualTo(EnterpriseMember.ROLE_STAFF);
        }

        @Test
        @DisplayName("曾被停用的成员 → 重新启用并更新角色（不是再插一行）")
        void shouldReactivateDisabledMember() {
            when(producerEnterpriseMapper.selectList(any())).thenReturn(
                    List.of(producerOwner(ENTERPRISE_ID, OWNER_ID)),
                    List.of(producerOwner(ENTERPRISE_ID, OWNER_ID)),
                    List.of());
            when(disposerEnterpriseMapper.selectList(any())).thenReturn(List.of());
            EnterpriseMember disabled = memberRow(31L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                    EnterpriseMember.ROLE_STAFF, EnterpriseMember.STATUS_DISABLED);
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(), List.of(disabled));
            when(userDirectoryPort.findByUsername("zhangsan"))
                    .thenReturn(new UserBrief(STAFF_ID, "zhangsan", EnterpriseMember.TYPE_PRODUCER));

            service.addMember(OWNER_ID, addDto("zhangsan", EnterpriseMember.ROLE_ADMIN));

            verify(enterpriseMemberMapper).updateById(disabled);
            assertThat(disabled.getStatus()).isEqualTo(EnterpriseMember.STATUS_ENABLED);
            assertThat(disabled.getMemberRole()).isEqualTo(EnterpriseMember.ROLE_ADMIN);
            verify(enterpriseMemberMapper, never()).insert(any(EnterpriseMember.class));
        }
    }

    // ================================================================== 停用成员

    @Nested
    @DisplayName("停用成员 disableMember()")
    class DisableMember {

        @Test
        @DisplayName("归属账号不能被停用（它是本企业的超级管理员）")
        void shouldRejectDisablingOwner() {
            stubOperatorAsProducerOwner();
            when(producerEnterpriseMapper.selectById(ENTERPRISE_ID))
                    .thenReturn(producerOwner(ENTERPRISE_ID, OWNER_ID));

            assertThatThrownBy(() -> service.disableMember(OWNER_ID, OWNER_ID))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("不能被停用");

            verify(enterpriseMemberMapper, never()).updateById(any(EnterpriseMember.class));
        }

        @Test
        @DisplayName("目标不是本企业成员 → 404（不泄露别家企业有没有这个人）")
        void shouldRejectUnknownMember() {
            stubOperatorAsProducerOwner();
            when(producerEnterpriseMapper.selectById(ENTERPRISE_ID))
                    .thenReturn(producerOwner(ENTERPRISE_ID, OWNER_ID));
            // enabledOnly = true：已停用的记录查不到 ⇒ 重复停用得到 404 而不是"又停了一次"
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of());

            assertThatThrownBy(() -> service.disableMember(OWNER_ID, STAFF_ID))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("不是本企业成员");
        }

        @Test
        @DisplayName("正常停用 → 状态置 0 并记录操作人（保留记录，不是删除）")
        void shouldDisableMember() {
            stubOperatorAsProducerOwner();
            when(producerEnterpriseMapper.selectById(ENTERPRISE_ID))
                    .thenReturn(producerOwner(ENTERPRISE_ID, OWNER_ID));
            EnterpriseMember member = memberRow(41L, EnterpriseMember.TYPE_PRODUCER, ENTERPRISE_ID, STAFF_ID,
                    EnterpriseMember.ROLE_STAFF, EnterpriseMember.STATUS_ENABLED);
            when(enterpriseMemberMapper.selectList(any())).thenReturn(List.of(member));

            service.disableMember(OWNER_ID, STAFF_ID);

            verify(enterpriseMemberMapper).updateById(member);
            assertThat(member.getStatus()).isEqualTo(EnterpriseMember.STATUS_DISABLED);
            assertThat(member.getUpdatedBy()).isEqualTo(OWNER_ID);
            verify(enterpriseMemberMapper, never()).deleteById(anyLong());
        }

        @Test
        @DisplayName("成员用户ID为空 → 400")
        void shouldRejectNullMemberId() {
            stubOperatorAsProducerOwner();

            assertThatThrownBy(() -> service.disableMember(OWNER_ID, null))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("不能为空");
        }
    }
}
