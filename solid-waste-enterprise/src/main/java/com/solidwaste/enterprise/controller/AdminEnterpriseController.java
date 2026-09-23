package com.solidwaste.enterprise.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.Result;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.common.util.PageUtils;
import com.solidwaste.enterprise.mapper.EnterpriseAdminMapper;
import com.solidwaste.enterprise.service.DisposerEnterpriseService;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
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
 *   <li><b>审核通过 / 驳回</b>：按「企业类型 + 企业ID」精准定位后更新审核状态</li>
 * </ul>
 * <p>
 * 由于产生企业和处置企业使用不同表存储，列表查询通过 {@link EnterpriseAdminMapper} 的
 * UNION ALL 在<b>数据库侧</b>完成合并、排序与分页（P1-4，取代了原先的「全量查询 + 内存排序 +
 * subList」实现）。
 * <p>
 * <b>审核接口必须携带企业类型（2026-09-23 修复）</b>：
 * 两张表的主键各自独立自增，合并列表里存在大量「id 相同、类型不同」的记录
 * （实测种子数据：产生企业 id 1..7、处置企业 id 1..6，<b>6/6 全部冲突</b>）。
 * 修复前审核接口<b>只接 id</b>，内部「先查产生企业、查不到再查处置企业」，
 * 于是管理员对处置企业点「通过」时，实际被置为已通过的是<b>同 id 的产生企业</b> ——
 * 一个从未被审核的企业被非法标记为通过。
 * <p>
 * 现在审核路径形如 {@code PUT /api/admin/enterprise/{type}/{id}/approve}：
 * <b>类型是路径的一部分，结构上无法省略</b>，不存在"猜错类型"的可能。
 * 旧的两段式路径（{@code /{id}/approve}）已不再映射，会直接 404 而不是退化成误审。
 * <p>
 * 接口路径前缀：/api/admin/enterprise，需要管理员权限。
 * <p>
 * <b>关键设计约定与易踩坑处</b>：
 * <ul>
 *   <li><b>合并列表的 id 不唯一</b>：两张表的主键各自独立自增，同一条列表里可能出现两条 id 相同、
 *       仅 {@code type}（PRODUCER / DISPOSER）不同的记录。前端若用 id 作为列表 key 会渲染错乱，
 *       必须用 {@code type + id} 组合定位；调审核接口时也必须把该行的 {@code type} 一并带上。</li>
 *   <li><b>type 不做静默容错</b>：只接受 PRODUCER / DISPOSER（大小写与首尾空格会被归一化），
 *       其余取值一律抛 {@link BusinessException}（400），
 *       避免把未知类型"兜底"成处置企业而再次出现审错对象。</li>
 *   <li><b>不存在不是错误</b>：审核接口在企业不存在时依旧返回 HTTP 200 且 {@code code=200}，
 *       只把提示语放进 message（"企业不存在"）。调用方必须读 message，不能只判断 code。</li>
 *   <li><b>驳回原因未落库</b>：{@code reason} 目前只在接口签名中存在，不写任何表/日志。</li>
 *   <li><b>审核结论会被企业自己覆盖</b>：企业端再次提交资料会把 auditStatus 重置为 0，
 *       管理端看到"已通过"的企业又变回待审属预期行为。</li>
 *   <li><b>缓存清除在 Service 层完成</b>：处置企业的审核会清掉两个维度的缓存
 *       （见 {@link DisposerEnterpriseService#auditEnterprise}），本控制器不直接接触缓存；
 *       产生企业没有缓存，因此无需处理。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/enterprise")
@PreAuthorize("hasRole('ADMIN')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class AdminEnterpriseController {

    /**
     * 企业类型取值 —— 产生企业
     * <p>
     * 与 {@link EnterpriseAdminMapper} 中 UNION 查询写死的 {@code 'PRODUCER'} 别名、
     * 以及前端列表行上的 {@code type} 字段必须保持一致。
     */
    private static final String TYPE_PRODUCER = "PRODUCER";
    /** 企业类型取值 —— 处置企业（同上，需与 SQL 别名、前端字段保持一致） */
    private static final String TYPE_DISPOSER = "DISPOSER";

    /** 产生企业服务（审核操作使用） */
    private final ProducerEnterpriseService producerService;
    /** 处置企业服务（审核操作使用；同时负责清除其 Redis 缓存） */
    private final DisposerEnterpriseService disposerService;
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
     *         —— 含 type 字段以区分企业类型；<b>前端必须把该 type 回传给审核接口</b>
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
     * 按「类型 + ID」精准定位目标企业并置为已通过，<b>不会再自动尝试另一种企业类型</b>。
     * <p>
     * 注意：企业不存在时<b>不抛异常</b>，返回 HTTP 200 + message="企业不存在"，
     * 前端需要判断 message 才能给出正确提示；此时也没有任何写库与清缓存动作。
     * <p>
     * 注意：本方法<b>无 @Transactional</b>，每次只做一条 updateById，单语句本身是原子的，
     * 且 {@code auditStatus} 是直接覆盖写，重复调用（幂等）不会产生副作用。
     *
     * @param type 企业类型（PRODUCER / DISPOSER）
     *             —— 大小写与首尾空格会被归一化；其它取值抛 400，不做兜底猜测
     * @param id   企业ID（在 {@code type} 指定的那张表内唯一）
     *             —— 路径变量，不可为 null
     * @return 操作结果
     *         —— message 为"已通过审核"或"企业不存在"，data 恒为 null
     * @throws BusinessException 当 type 缺失或不是 PRODUCER / DISPOSER 时
     *         （错误码 400；避免静默兜底成处置企业而审错对象）
     */
    @PutMapping("/{type}/{id}/approve")
    public Result<Void> approve(@PathVariable String type, @PathVariable Long id) {
        boolean audited = audit(type, id, AuditStatusEnum.APPROVED);
        return Result.ok(audited ? "已通过审核" : "企业不存在", null);
    }

    /**
     * 审核驳回企业
     * <p>
     * 与 {@link #approve} 完全相同的定位方式与限制（必须显式给出 type）。
     * <p>
     * 注意：{@code reason} <b>不会被持久化</b>，也不会写入日志，接口语义与实际行为不一致 ——
     * 前端若展示"驳回原因"只能自行保存，不要期待下次查询能取回。
     *
     * @param type   企业类型（PRODUCER / DISPOSER）
     *               —— 大小写与首尾空格会被归一化；其它取值抛 400
     * @param id     企业ID（在 {@code type} 指定的那张表内唯一）
     *               —— 路径变量，不可为 null
     * @param reason 驳回原因（可选，暂未持久化存储）
     *               —— 传了也不会落库
     * @return 操作结果
     *         —— message 为"已驳回"或"企业不存在"，data 恒为 null
     * @throws BusinessException 当 type 缺失或不是 PRODUCER / DISPOSER 时
     */
    @PutMapping("/{type}/{id}/reject")
    public Result<Void> reject(@PathVariable String type, @PathVariable Long id,
                              @RequestParam(required = false) String reason) {
        boolean audited = audit(type, id, AuditStatusEnum.REJECTED);
        return Result.ok(audited ? "已驳回" : "企业不存在", null);
    }

    /**
     * 审核调度：按企业类型把请求分发给对应的服务
     * <p>
     * <b>这里是修复"审错对象"的核心</b>：类型由调用方显式给出，
     * 分发时只访问该类型对应的那一张表，不再有"先查产生企业、命中即 return"的隐式优先级。
     * <p>
     * 注意：两种类型走的是不同的 Service 方法，其缓存处理也不同 ——
     * 处置企业会清两个维度的 Redis 缓存，产生企业没有缓存。
     * 新增企业类型时，此处的分支与
     * {@link #normalizeType(String)} 的白名单必须同步扩展。
     *
     * @param type   原始类型字符串（可为任意大小写，含首尾空格）
     * @param id     企业ID
     * @param status 目标审核状态
     * @return {@code true} 表示企业存在且已更新；{@code false} 表示该类型下不存在该 id
     * @throws BusinessException 类型不合法时（错误码 400）
     */
    private boolean audit(String type, Long id, AuditStatusEnum status) {
        String normalized = normalizeType(type);
        if (TYPE_PRODUCER.equals(normalized)) {
            return producerService.auditEnterprise(id, status);
        }
        return disposerService.auditEnterprise(id, status);
    }

    /**
     * 归一化并校验企业类型
     * <p>
     * 归一化规则与注册接口保持一致的风格（见 {@code AuthServiceImpl} 对 role 的处理）：
     * 去除首尾空格 + 转大写，因此 {@code disposer}、{@code " DISPOSER "} 都能被接受。
     * <p>
     * <b>刻意不做"未知类型兜底成处置企业"</b>：一旦兜底，传错类型就会静默审错表，
     * 正是本次要修掉的那类缺陷；这里宁可报 400 让调用方立刻暴露问题。
     *
     * @param type 原始类型字符串
     * @return 归一化后的类型（PRODUCER / DISPOSER）
     * @throws BusinessException 为空或不在白名单内时（错误码 400）
     */
    private String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            throw new BusinessException(400, "企业类型不能为空，仅支持 PRODUCER 或 DISPOSER");
        }
        // Locale.ROOT 而非默认 Locale：避免土耳其语等区域把 "i" 转成 "İ" 导致匹配失败
        String normalized = type.trim().toUpperCase(Locale.ROOT);
        if (!TYPE_PRODUCER.equals(normalized) && !TYPE_DISPOSER.equals(normalized)) {
            throw new BusinessException(400, "企业类型不合法，仅支持 PRODUCER 或 DISPOSER");
        }
        return normalized;
    }
}
