package com.solidwaste.enterprise.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.BusinessException;
import com.solidwaste.enterprise.dto.EnterpriseMemberDTO;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.EnterpriseMember;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.EnterpriseMemberMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.enterprise.port.UserDirectoryPort;
import com.solidwaste.enterprise.service.EnterpriseMemberService;
import com.solidwaste.enterprise.vo.EnterpriseMemberVO;
import com.solidwaste.enterprise.vo.EnterpriseRef;
import com.solidwaste.enterprise.vo.UserBrief;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 企业成员服务实现
 *
 * <b>实现层面的关键约定</b>
 * <ul>
 *   <li><b>一律用 {@code selectList} + 取第一条，不用 {@code selectOne}</b>：
 *       {@code selectOne} 在查到多行时会抛 {@code TooManyResultsException}。
 *       本工程的历史数据里确实存在"同一账号绑了多家企业"的可能（seed 脚本手工改过库），
 *       查询不该因为一条脏数据而把整个页面打成 500 —— 取第一条并告警，
 *       让功能继续可用，同时把问题暴露在日志里。</li>
 *   <li><b>身份一律由服务端推导</b>：操作人来自 JWT（Controller 传入的个人ID），
 *       企业来自归属账号/成员表；请求体里<b>没有</b>企业ID，所以不存在"越权指定企业"的入口。</li>
 *   <li><b>用户名批量反查</b>：成员列表先收集 userId 再一次性查名字（见 {@link UserDirectoryPort}），
 *       不在循环里逐个查。</li>
 *   <li><b>查不到的账号显示为"（账号已删除）"</b>：成员行是历史事实，
 *       账号被删不该让整个列表失败，但也不能显示成空白（会让人以为前端坏了）。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EnterpriseMemberServiceImpl implements EnterpriseMemberService {

    /** 用户ID → 用户名反查不到时的占位显示 */
    private static final String UNKNOWN_USERNAME = "（账号已删除）";

    private final EnterpriseMemberMapper enterpriseMemberMapper;
    private final ProducerEnterpriseMapper producerEnterpriseMapper;
    private final DisposerEnterpriseMapper disposerEnterpriseMapper;
    private final UserDirectoryPort userDirectoryPort;

    @Override
    public EnterpriseRef resolveEnterprise(Long userId) {
        if (userId == null) {
            return null;
        }
        // 归属账号优先：它是最强绑定，且是唯一在历史数据里真实存在的绑定
        EnterpriseRef ownerRef = ownerEnterprise(userId);
        if (ownerRef != null) {
            return ownerRef;
        }
        EnterpriseMember member = firstEnabledMembership(userId);
        return member == null ? null : new EnterpriseRef(member.getEnterpriseType(), member.getEnterpriseId());
    }

    @Override
    public boolean isAdmin(Long userId) {
        if (userId == null) {
            return false;
        }
        if (ownerEnterprise(userId) != null) {
            return true;
        }
        EnterpriseMember member = firstEnabledMembership(userId);
        return member != null && EnterpriseMember.ROLE_ADMIN.equals(member.getMemberRole());
    }

    @Override
    public boolean isMemberOf(EnterpriseRef ref, Long userId) {
        if (ref == null || userId == null) {
            return false;
        }
        Long ownerUserId = ownerUserId(ref);
        if (ownerUserId != null && ownerUserId.equals(userId)) {
            return true;
        }
        // enabledOnly = false：离职员工的记录已被停用，但"曾属于本企业"仍然成立，
        // 这正是记忆转交（离职交接）必须认定的事实
        return findMembershipOf(ref, userId, false) != null;
    }

    @Override
    public List<EnterpriseMemberVO> listMembers(Long operatorUserId) {
        EnterpriseRef ref = requireAdmin(operatorUserId);

        List<EnterpriseMember> rows = enterpriseMemberMapper.selectList(
                new LambdaQueryWrapper<EnterpriseMember>()
                        .eq(EnterpriseMember::getEnterpriseType, ref.enterpriseType())
                        .eq(EnterpriseMember::getEnterpriseId, ref.enterpriseId())
                        .orderByAsc(EnterpriseMember::getId));

        List<EnterpriseMemberVO> result = new ArrayList<>(rows.size() + 1);

        // 归属账号是隐式成员：本表里没有它的行，但界面上必须看得到（否则"成员列表里没有我自己"）
        Long ownerUserId = ownerUserId(ref);
        if (ownerUserId != null) {
            result.add(buildOwnerVO(ownerUserId));
        }

        Set<Long> userIds = new LinkedHashSet<>();
        for (EnterpriseMember row : rows) {
            userIds.add(row.getUserId());
        }
        Map<Long, String> usernameMap = userIds.isEmpty()
                ? Map.of()
                : userDirectoryPort.findUsernames(userIds);

        for (EnterpriseMember row : rows) {
            EnterpriseMemberVO vo = new EnterpriseMemberVO();
            vo.setId(row.getId());
            vo.setUserId(row.getUserId());
            vo.setUsername(usernameMap.getOrDefault(row.getUserId(), UNKNOWN_USERNAME));
            vo.setMemberRole(row.getMemberRole());
            vo.setStatus(row.getStatus());
            vo.setOwner(false);
            vo.setCreateTime(row.getCreateTime());
            result.add(vo);
        }
        return result;
    }

    @Override
    public EnterpriseMemberVO addMember(Long operatorUserId, EnterpriseMemberDTO dto) {
        EnterpriseRef ref = requireAdmin(operatorUserId);

        UserBrief user = userDirectoryPort.findByUsername(dto.getUsername());
        if (user == null) {
            // 404：管理员输错了名字是正常业务分支，不该变成 500
            throw new BusinessException(404, "用户不存在：" + dto.getUsername());
        }
        validateCandidate(ref, user);

        String memberRole = dto.getMemberRole() == null ? EnterpriseMember.ROLE_STAFF : dto.getMemberRole();
        EnterpriseMember existing = findMembershipOf(ref, user.id(), false);
        if (existing != null && EnterpriseMember.STATUS_ENABLED.equals(existing.getStatus())) {
            throw new BusinessException(400, "该账号已是本企业成员：" + user.username());
        }

        if (existing != null) {
            // 曾经被停用：重新启用并更新角色（而不是撞唯一键）
            existing.setMemberRole(memberRole);
            existing.setStatus(EnterpriseMember.STATUS_ENABLED);
            existing.setUpdatedBy(operatorUserId);
            enterpriseMemberMapper.updateById(existing);
            log.info("重新启用企业成员：enterprise=({},{}), userId={}, role={}, operator={}",
                    ref.enterpriseType(), ref.enterpriseId(), user.id(), memberRole, operatorUserId);
            return toVO(existing, user.username());
        }

        EnterpriseMember member = new EnterpriseMember();
        member.setEnterpriseType(ref.enterpriseType());
        member.setEnterpriseId(ref.enterpriseId());
        member.setUserId(user.id());
        member.setMemberRole(memberRole);
        member.setStatus(EnterpriseMember.STATUS_ENABLED);
        member.setCreatedBy(operatorUserId);
        member.setUpdatedBy(operatorUserId);
        enterpriseMemberMapper.insert(member);
        log.info("新增企业成员：enterprise=({},{}), userId={}, role={}, operator={}",
                ref.enterpriseType(), ref.enterpriseId(), user.id(), memberRole, operatorUserId);
        return toVO(member, user.username());
    }

    @Override
    public void disableMember(Long operatorUserId, Long memberUserId) {
        EnterpriseRef ref = requireAdmin(operatorUserId);

        if (memberUserId == null) {
            throw new BusinessException(400, "成员用户ID不能为空");
        }
        Long ownerUserId = ownerUserId(ref);
        if (memberUserId.equals(ownerUserId)) {
            throw new BusinessException(400, "企业归属账号不能被停用（它是本企业的超级管理员）");
        }

        EnterpriseMember member = findMembershipOf(ref, memberUserId, true);
        if (member == null) {
            throw new BusinessException(404, "该用户不是本企业成员");
        }
        member.setStatus(EnterpriseMember.STATUS_DISABLED);
        member.setUpdatedBy(operatorUserId);
        enterpriseMemberMapper.updateById(member);
        log.info("停用企业成员：enterprise=({},{}), userId={}, operator={}",
                ref.enterpriseType(), ref.enterpriseId(), memberUserId, operatorUserId);
    }

    // ------------------------------------------------------------------ 内部方法

    /**
     * 校验操作人是本企业管理员，返回其企业身份
     *
     * @throws BusinessException 无所属企业（400）或不是管理员（403）
     */
    private EnterpriseRef requireAdmin(Long operatorUserId) {
        EnterpriseRef ref = resolveEnterprise(operatorUserId);
        if (ref == null) {
            throw new BusinessException(400, "当前账号未关联任何企业，无法管理成员");
        }
        if (!isAdmin(operatorUserId)) {
            // 403：已登录、也有企业，但权限不够（与"未登录"的 401 区分开，
            // 前端据此提示"请联系企业管理员"，而不是把人踢回登录页）
            throw new BusinessException(403, "只有企业管理员可以管理成员");
        }
        return ref;
    }

    /** 归属账号（最强的企业绑定）；查不到返回 null */
    private EnterpriseRef ownerEnterprise(Long userId) {
        ProducerEnterprise producer = firstOf(producerEnterpriseMapper.selectList(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, userId)));
        if (producer != null) {
            return new EnterpriseRef(EnterpriseMember.TYPE_PRODUCER, producer.getId());
        }
        DisposerEnterprise disposer = firstOf(disposerEnterpriseMapper.selectList(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, userId)));
        if (disposer != null) {
            return new EnterpriseRef(EnterpriseMember.TYPE_DISPOSER, disposer.getId());
        }
        return null;
    }

    /** 某企业的归属账号ID（不存在时返回 null） */
    private Long ownerUserId(EnterpriseRef ref) {
        if (EnterpriseMember.TYPE_PRODUCER.equals(ref.enterpriseType())) {
            ProducerEnterprise producer = producerEnterpriseMapper.selectById(ref.enterpriseId());
            return producer == null ? null : producer.getUserId();
        }
        DisposerEnterprise disposer = disposerEnterpriseMapper.selectById(ref.enterpriseId());
        return disposer == null ? null : disposer.getUserId();
    }

    /** 该用户作为"员工"的启用成员记录（不含归属账号）；查不到返回 null */
    private EnterpriseMember firstEnabledMembership(Long userId) {
        return firstOf(enterpriseMemberMapper.selectList(
                new LambdaQueryWrapper<EnterpriseMember>()
                        .eq(EnterpriseMember::getUserId, userId)
                        .eq(EnterpriseMember::getStatus, EnterpriseMember.STATUS_ENABLED)));
    }

    /**
     * 查某企业下的成员记录
     *
     * @param enabledOnly 是否只算启用中的（停用记录用于"重新启用"分支，需要能看到）
     */
    private EnterpriseMember findMembershipOf(EnterpriseRef ref, Long userId, boolean enabledOnly) {
        LambdaQueryWrapper<EnterpriseMember> wrapper = new LambdaQueryWrapper<EnterpriseMember>()
                .eq(EnterpriseMember::getEnterpriseType, ref.enterpriseType())
                .eq(EnterpriseMember::getEnterpriseId, ref.enterpriseId())
                .eq(EnterpriseMember::getUserId, userId);
        if (enabledOnly) {
            wrapper.eq(EnterpriseMember::getStatus, EnterpriseMember.STATUS_ENABLED);
        }
        return firstOf(enterpriseMemberMapper.selectList(wrapper));
    }

    /**
     * 校验候选成员能否加入本企业
     * <p>
     * 拦掉的都是"能让归属与配额失去唯一答案"的情况：角色不对、管理员账号、
     * 已是别家企业的归属账号、已属于别的企业。
     */
    private void validateCandidate(EnterpriseRef ref, UserBrief user) {
        String expectedRole = EnterpriseMember.TYPE_PRODUCER.equals(ref.enterpriseType())
                ? EnterpriseMember.TYPE_PRODUCER : EnterpriseMember.TYPE_DISPOSER;
        if (!expectedRole.equals(user.role())) {
            throw new BusinessException(400, "该账号的角色与本企业类型不符（账号角色：" + user.role() + "）");
        }
        EnterpriseRef belonged = resolveEnterprise(user.id());
        if (belonged == null) {
            return;
        }
        if (belonged.equals(ref)) {
            throw new BusinessException(400, "该账号已是本企业成员：" + user.username());
        }
        throw new BusinessException(400, "该账号已属于其它企业（" + belonged.enterpriseType()
                + " " + belonged.enterpriseId() + "），请先从原企业移除");
    }

    /** 归属账号行的视图对象（合成行，表中没有对应记录） */
    private EnterpriseMemberVO buildOwnerVO(Long ownerUserId) {
        Map<Long, String> usernameMap = userDirectoryPort.findUsernames(List.of(ownerUserId));
        EnterpriseMemberVO vo = new EnterpriseMemberVO();
        vo.setId(null);
        vo.setUserId(ownerUserId);
        vo.setUsername(usernameMap.getOrDefault(ownerUserId, UNKNOWN_USERNAME));
        vo.setMemberRole(EnterpriseMember.ROLE_ADMIN);
        vo.setStatus(EnterpriseMember.STATUS_ENABLED);
        vo.setOwner(true);
        vo.setCreateTime(null);
        return vo;
    }

    private EnterpriseMemberVO toVO(EnterpriseMember member, String username) {
        EnterpriseMemberVO vo = new EnterpriseMemberVO();
        vo.setId(member.getId());
        vo.setUserId(member.getUserId());
        vo.setUsername(username);
        vo.setMemberRole(member.getMemberRole());
        vo.setStatus(member.getStatus());
        vo.setOwner(false);
        vo.setCreateTime(member.getCreateTime());
        return vo;
    }

    /**
     * 取第一条并记录"脏数据"告警
     * <p>
     * 刻意不用 {@code selectOne}：多行时它抛 {@code TooManyResultsException}，
     * 一条历史脏数据就能让整个成员页面变成 500。取第一条 + 告警是"可用性优先"的取舍。
     */
    private <T> T firstOf(List<T> list) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        if (list.size() > 1) {
            log.warn("企业归属/成员查询命中 {} 条记录，已取第一条（存在脏数据，建议人工核对）", list.size());
        }
        return list.get(0);
    }
}
