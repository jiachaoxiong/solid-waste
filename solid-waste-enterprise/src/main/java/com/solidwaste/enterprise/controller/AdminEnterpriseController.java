package com.solidwaste.enterprise.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.util.PageUtils;
import com.solidwaste.common.Result;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.EnterpriseAdminMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 管理端 - 企业审核控制器
 * <p>
 * 为系统管理员提供企业信息的综合管理功能：
 * <ul>
 *   <li><b>企业列表查询</b>：合并展示产生企业和处置企业，支持按审核状态筛选和分页</li>
 *   <li><b>审核通过</b>：将企业审核状态改为"已通过"</li>
 *   <li><b>审核驳回</b>：将企业审核状态改为"已驳回"</li>
 * </ul>
 * <p>
 * 由于产生企业和处置企业使用不同表存储，列表查询通过 {@link EnterpriseAdminMapper} 的
 * UNION ALL 在<b>数据库侧</b>完成合并、排序与分页（P1-4，取代了原先的「全量查询 + 内存排序 +
 * subList」实现）；审核操作仍通过尝试匹配两种企业类型来执行。
 * <p>
 * 接口路径前缀：/api/admin/enterprise，需要管理员权限。
 * <p>
 * <b>关键设计约定与易踩坑处</b>：
 * <ul>
 *   <li><b>合并列表的 id 不唯一</b>：两张表的主键各自独立自增，同一条列表里可能出现两条 id 相同、
 *       仅 {@code type}（PRODUCER / DISPOSER）不同的记录。前端若用 id 作为列表 key 会渲染错乱，
 *       必须用 {@code type + id} 组合定位。</li>
 *   <li><b>审核接口按固定顺序探测企业类型</b>：先查产生企业表，未命中再查处置企业表，
 *       命中即返回。因此当同 id 的企业在两表中<b>同时存在</b>时，产生企业会被优先处理，
 *       处置企业那条<b>永远无法通过本接口被审核</b>（这是"单 id + 两表"设计的固有限制，
 *       前端从列表带上 type 才能彻底解决）。</li>
 *   <li><b>不存在不是错误</b>：审核接口在企业不存在时依旧返回 HTTP 200 且 {@code code=0}，
 *       只把提示语放进 message（"企业不存在"）。调用方必须读 message，不能只判断 code。</li>
 *   <li><b>驳回原因未落库</b>：{@code reason} 目前只在接口签名中存在，不写任何表/日志。</li>
 *   <li><b>审核结论会被企业自己覆盖</b>：企业端再次提交资料会把 auditStatus 重置为 0，
 *       管理端看到"已通过"的企业又变回待审属预期行为。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/enterprise")
@PreAuthorize("hasRole('ADMIN')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class AdminEnterpriseController {

    /** 产生企业 MyBatis-Plus Mapper（审核操作使用） */
    private final ProducerEnterpriseMapper producerMapper;
    /** 处置企业 MyBatis-Plus Mapper（审核操作使用） */
    private final DisposerEnterpriseMapper disposerMapper;
    /** 管理端合并分页查询 Mapper（列表查询使用） */
    private final EnterpriseAdminMapper enterpriseAdminMapper;

    /**
     * 查询企业列表（合并产生企业和处置企业）
     * <p>
     * 通过 {@link EnterpriseAdminMapper} 的 UNION ALL 在数据库侧完成两表合并、
     * 按注册时间倒序排序与分页，应用侧不再加载全量数据（P1-4）。
     * <p>
     * 注意：返回的 {@code Map} 是数据库列别名映射（name / creditCode / registerTime 等），
     * 并非实体对象，字段类型可能因 JDBC 驱动而异（如时间字段可能是 Timestamp）；
     * 两表中互不存在的列以 null 出现（产生企业没有 annualCapacity，处置企业没有 industryType）。
     * <p>
     * 注意：分页参数先经 {@link PageUtils} 归一化，size 会被<b>截断</b>到 100 而非报错，
     * 调用方无法从响应中感知参数被改写。
     *
     * @param auditStatus 审核状态筛选条件（0:待审 1:已通过 2:已驳回），null 表示全部
     *                    —— 该值通过预编译参数绑定进入 SQL，不会引起注入
     * @param page        页码（从1开始）
     *                    —— null 或 &lt;1 会被纠正为 1
     * @param size        每页条数（上限见 {@link PageUtils#MAX_SIZE}）
     *                    —— null 或 &lt;1 会被纠正为 10
     * @return 分页后的企业列表，每条记录包含企业基本信息和审核状态
     *         —— 含 type 字段以区分企业类型
     */
    @GetMapping("/list")
    public Result<PageResult<Map<String, Object>>> list(
            @RequestParam(required = false) Integer auditStatus,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {

        // 先归一化再下发查询：防止 size=100000 这类请求造成大范围扫描与内存膨胀
        // 必须在查询之前执行，放到 PageResult 里再纠正就来不及了（LIMIT 早已发给数据库）
        int safePage = PageUtils.normalizePage(page);
        int safeSize = PageUtils.normalizeSize(size);

        // 分页由 MyBatis-Plus 分页插件自动改写 SQL 并生成 count 查询
        // 注意：插件只会改写第一条 SELECT，UNION ALL 整体会被包成子查询分页，ORDER BY 保留在外层
        Page<Map<String, Object>> pageParam = new Page<>(safePage, safeSize);
        IPage<Map<String, Object>> result =
                enterpriseAdminMapper.selectMergedEnterprisePage(pageParam, auditStatus);

        // total 由插件生成的 count 语句得出（对 UNION 结果计数），而不是内存列表长度
        return Result.ok(PageResult.of(result.getTotal(), safePage, safeSize, result.getRecords()));
    }

    /**
     * 审核通过企业
     * <p>
     * 根据ID依次尝试匹配产生企业和处置企业，找到后将其审核状态设为"已通过"。
     * 如果两种类型都没有匹配到，返回"企业不存在"。
     * <p>
     * 注意：<b>先产生企业、后处置企业</b>的顺序是硬编码的 —— 两表 id 可能重复，
     * 命中产生企业后立即返回，不会再去看处置企业表，因此处置企业同 id 记录无法被审核。
     * <p>
     * 注意：企业不存在时<b>不抛异常</b>，返回 HTTP 200 + code=0 + message="企业不存在"，
     * 前端需要判断 message 才能给出正确提示。
     * <p>
     * 注意：本方法<b>无 @Transactional</b>，但每次只做一条 updateById，单语句本身是原子的，
     * 且 {@code auditStatus} 是直接覆盖写，重复调用（幂等）不会产生副作用。
     *
     * @param id 企业ID（可能属于产生企业表或处置企业表）
     *           —— 路径变量，不可为 null
     * @return 操作结果
     *         —— message 为"已通过审核"或"企业不存在"，data 恒为 null
     */
    @PutMapping("/{id}/approve")
    public Result<Void> approve(@PathVariable Long id) {
        // 先尝试匹配产生企业：selectById 自带逻辑删除条件，已删除企业视为不存在
        ProducerEnterprise producer = producerMapper.selectById(id);
        if (producer != null) {
            // 用枚举常量而非字面量 1，避免状态码含义变更时遗漏此处
            producer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            producerMapper.updateById(producer);
            return Result.ok("已通过审核", null);
        }
        // 再尝试匹配处置企业（仅在产生企业表未命中时执行，两表 id 相同时处置企业会被跳过）
        DisposerEnterprise disposer = disposerMapper.selectById(id);
        if (disposer != null) {
            // 注意：这里直接改库，不会清除 DisposerEnterpriseServiceImpl 的 Redis 缓存，
            // 企业端 /info 在缓存过期前仍可能读到旧的 auditStatus
            disposer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            disposerMapper.updateById(disposer);
            return Result.ok("已通过审核", null);
        }
        // 两张表都没有：属于业务上的"资源不存在"，但当前实现仍返回成功码，仅用 message 表达
        return Result.ok("企业不存在", null);
    }

    /**
     * 审核驳回企业
     * <p>
     * 根据ID依次尝试匹配产生企业和处置企业，找到后将其审核状态设为"已驳回"。
     * 如果两种类型都没有匹配到，返回"企业不存在"。
     * <p>
     * 注意：与 {@link #approve} 完全相同的探测顺序与限制（产生企业优先，同 id 处置企业无法被驳回）。
     * <p>
     * 注意：{@code reason} <b>不会被持久化</b>，也不会写入日志，接口语义与实际行为不一致 ——
     * 前端若展示"驳回原因"只能自行保存，不要期待下次查询能取回。
     *
     * @param id     企业ID（可能属于产生企业表或处置企业表）
     *               —— 路径变量，不可为 null
     * @param reason 驳回原因（可选，暂未持久化存储）
     *               —— 传了也不会落库
     * @return 操作结果
     *         —— message 为"已驳回"或"企业不存在"，data 恒为 null
     */
    @PutMapping("/{id}/reject")
    public Result<Void> reject(@PathVariable Long id, @RequestParam(required = false) String reason) {
        // 先尝试匹配产生企业
        ProducerEnterprise producer = producerMapper.selectById(id);
        if (producer != null) {
            // 驳回同样只是覆盖状态字段：不会通知企业、不记录原因，企业端需主动刷新才能看到
            producer.setAuditStatus(AuditStatusEnum.REJECTED.getCode());
            producerMapper.updateById(producer);
            return Result.ok("已驳回", null);
        }
        // 再尝试匹配处置企业
        DisposerEnterprise disposer = disposerMapper.selectById(id);
        if (disposer != null) {
            // 同样不会清除处置企业的 userId/id 维度缓存，属于已知的缓存未失效点
            disposer.setAuditStatus(AuditStatusEnum.REJECTED.getCode());
            disposerMapper.updateById(disposer);
            return Result.ok("已驳回", null);
        }
        return Result.ok("企业不存在", null);
    }
}
