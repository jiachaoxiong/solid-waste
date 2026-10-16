package com.solidwaste.member;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.auth.entity.User;
import com.solidwaste.auth.mapper.UserMapper;
import com.solidwaste.enterprise.port.UserDirectoryPort;
import com.solidwaste.enterprise.vo.UserBrief;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户目录端口的实现 —— 企业模块查 {@code t_user} 的唯一出口
 * <p>
 * <b>为什么放在 server 模块</b>：企业模块依赖只有 {@code common}，看不到 auth 的
 * {@code UserMapper}；server 模块是唯一同时看得见两边的地方（依赖 auth + enterprise + ai）。
 * 与 {@code com.solidwaste.quota.AiQuotaServiceImpl}（实现 ai 的配额端口）同一套路数。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>逻辑删除自动生效</b>：{@code User} 继承 {@code BaseEntity}，其 {@code deleted} 字段带
 *       {@code @TableLogic}，MyBatis-Plus 会自动追加 {@code deleted = 0} ——
 *       所以"已注销的账号"在这里查不到，添加成员时会得到"用户名不存在"。
 *       这是想要的行为（不该把离职注销的账号拉回企业），但错误文案因此不能太绝对
 *       （见 {@link com.solidwaste.enterprise.service.EnterpriseMemberService#addMember}）。</li>
 *   <li><b>只返回三个字段</b>：{@link UserBrief} 刻意不含密码哈希、手机号、邮箱
 *       —— 端口返回体越小，越不容易在日志或异常信息里泄露。</li>
 *   <li><b>不打印用户实体</b>：{@code User} 的 {@code @Data} 生成的 {@code toString()}
 *       会带上 BCrypt 密文，因此本类只记 id / username。</li>
 *   <li><b>批量查询用 {@code selectBatchIds}</b>：成员列表是页面级查询，
 *       逐个查会变成 N+1 次数据库往返。空集合直接短路返回空 Map
 *       （{@code IN ()} 是非法 SQL）。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserDirectoryPortImpl implements UserDirectoryPort {

    /**
     * 用户表 Mapper
     * <p>
     * 直接用 MyBatis-Plus 的 {@code BaseMapper}：auth 模块的 {@code UserMapper}
     * 没有任何自定义 SQL，查询条件全部由本类用 λ Wrapper 表达，
     * 因此不会把"用户表的列名"固化到企业模块里。
     */
    private final UserMapper userMapper;

    @Override
    public UserBrief findByUsername(String username) {
        if (!StringUtils.hasText(username)) {
            // 空用户名在这里就返回 null，而不是拼一个 LIKE '%' 去扫全表
            return null;
        }
        String trimmed = username.trim();
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<User>()
                .eq(User::getUsername, trimmed)
                // 数据库侧有唯一索引 uk_username，正常最多一行；这里仍加 LIMIT 1，
                // 是为了让"历史脏数据导致多行"表现为"取第一条并告警"而不是 TooManyResultsException
                .last("LIMIT 1");
        User user = userMapper.selectOne(wrapper);
        if (user == null) {
            return null;
        }
        return new UserBrief(user.getId(), user.getUsername(), user.getRole());
    }

    @Override
    public Map<Long, String> findUsernames(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            // selectBatchIds(空集合) 会生成 IN () —— 非法 SQL，必须在进数据库前短路
            return Collections.emptyMap();
        }
        List<User> users = userMapper.selectBatchIds(userIds);
        Map<Long, String> result = new LinkedHashMap<>();
        for (User user : users) {
            result.put(user.getId(), user.getUsername());
        }
        if (result.size() < userIds.size()) {
            // 用户不可见的原因不止"注销"：也可能是这次查询的 id 本来就不存在。
            // 不断言原因，只留下数量线索，调用方按"未知用户"渲染即可
            log.debug("批量查用户名时有 {} 个用户ID未返回（已注销或不存在），请求 {} 个",
                    userIds.size() - result.size(), userIds.size());
        }
        return result;
    }
}
