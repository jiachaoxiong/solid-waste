package com.solidwaste.waste.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.util.PageUtils;
import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.common.util.DesensitizeUtil;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import com.solidwaste.waste.dto.WasteDetailVO;
import com.solidwaste.waste.dto.WastePublishDTO;
import com.solidwaste.waste.dto.WasteQueryDTO;
import com.solidwaste.waste.entity.WasteCategory;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteCategoryMapper;
import com.solidwaste.waste.service.WasteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 固废管理控制器
 * <p>
 * 负责固废信息的全生命周期管理，包括：
 * <ul>
 *   <li>产生企业端：固废信息的发布、修改、下架、查询</li>
 *   <li>公开接口：固废市场浏览、详情查看、分类树获取</li>
 *   <li>管理端：固废分类的增删改查</li>
 * </ul>
 *
 * <p><b>关键设计约定</b>
 * <ul>
 *   <li><b>身份只来自 JWT</b>：凡是需要知道「我是谁」的地方都经 {@code CurrentUserUtil}
 *       从登录上下文取 userId，再换算为<b>产生企业ID</b>；<b>绝不</b>从请求参数接收
 *       producerId / userId，否则任何登录用户改个参数就能操作他人固废（越权 / IDOR）。</li>
 *   <li><b>路由按角色分三类</b>：{@code /api/producer/waste/**} 需 ROLE_PRODUCER、
 *       {@code /api/public/**} 完全公开（无需登录）、{@code /api/admin/category/**} 需 ROLE_ADMIN。
 *       权限由方法上的 {@code @PreAuthorize} 声明式校验，控制器内部不再重复判角色。</li>
 *   <li><b>分页参数统一归一化</b>：分页接口在调用 Service <b>之前</b>先用 {@code PageUtils}
 *       纠正 page/size（非法值回落默认值、超限截断为 100），因为 Service 层不做任何校验。</li>
 *   <li><b>统一响应</b>：所有方法返回 {@code Result<T>}，控制器内不写 try-catch；
 *       业务异常由全局异常处理器转成响应体（HTTP 状态仍为 200，前端按响应体 code 判断）。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>{@link #publish} 传给 Service 的是<b>企业ID</b>，而 {@link #update} 与 {@link #offline}
 *       传的是<b>用户ID</b>（由 Service 内部再换算成企业ID）。这一不一致是本类最容易踩的坑，
 *       改动时务必对照 Service 的方法签名。</li>
 *   <li>分类管理接口虽然限定了管理员角色，但 {@code @RequestBody WasteCategory} <b>没有任何
 *       服务端校验</b>：父分类是否存在、编码是否重复、名称是否为空一概不校验；
 *       修改接口靠「路径 id 覆盖请求体 id」兜底，删除接口靠逻辑删除兜底。</li>
 *   <li>{@link #buildTree} 会一次性把全部分类加载进内存再递归建树，
 *       分类量级增长后需要改为懒加载或加缓存。</li>
 *   <li>分类是<b>多级树</b>但级联删除只删一层，且不校验是否仍有固废引用该分类。</li>
 * </ul>
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class WasteController {

    private final WasteService wasteService;
    private final WasteCategoryMapper wasteCategoryMapper;

    /**
     * 产生企业服务 —— 用于把 JWT 中的 userId 解析为产生企业ID
     */
    private final ProducerEnterpriseService producerEnterpriseService;

    /**
     * 解析当前登录用户绑定的产生企业ID
     * <p>
     * waste_info.producer_id 存的是<b>企业ID</b>，而 JWT 中只有 userId，必须转换；
     * 转换基于服务端解析出的身份，客户端无法伪造。
     * <p>
     * <b>注意</b>：本方法<b>不会返回 null</b> —— 未登录时 {@code CurrentUserUtil.getUserId()}
     * 直接抛 401；用户尚未完善企业信息时 {@code getCurrentEnterprise} 抛业务异常。
     * 两条失败路径都是异常而不是空值，因此调用方既不需要也无法做判空。
     * <p>
     * <b>注意</b>：每次调用都会查询一次企业表，同一请求内多处使用时建议提取为局部变量复用。
     * <p>
     * <b>注意</b>：入口是 JWT 中的 <b>userId</b>，出口是 <b>企业ID</b>，两者不可互换使用。
     *
     * @return 当前登录用户对应的产生企业ID
     * @throws com.solidwaste.common.BusinessException 未登录或登录态失效（code=401）
     * @throws com.solidwaste.common.BusinessException 该用户尚未完善企业信息（code=500）
     */
    private Long currentProducerEnterpriseId() {
        // 先取 JWT 身份（未登录会抛 401），再由企业服务换算为企业ID；企业未完善时由服务层抛业务异常
        return producerEnterpriseService.getCurrentEnterprise(CurrentUserUtil.getUserId()).getId();
    }

    // ===== 产生企业端 =====

    /**
     * 产生企业发布固废信息
     * <p>
     * 将固废信息发布到平台市场，供处置企业浏览和接单。
     * 发布后固废状态自动设为「待处置」。发布者身份取自 JWT，
     * <b>不接受客户端传入 producerId</b>，否则可冒用他人企业名义发布固废。
     * <p>
     * <b>注意</b>：这里传给 Service 的是<b>企业ID</b>（{@link #currentProducerEnterpriseId()} 的返回值），
     * 与 {@link #update}、{@link #offline} 传用户ID 的约定不同，改动时不要看串。
     * <p>
     * <b>注意</b>：DTO 由 {@code @Valid} 触发校验，categoryId / wasteName / quantity /
     * storageAddress 任一缺失会直接返回参数错误，Service 根本不会被调用。
     * <p>
     * <b>注意</b>：状态与发布时间由 Service 强制设置，无法通过请求体指定；
     * 发布后的固废状态固定为「待处置(1)」。
     *
     * @param dto 固废发布请求体，包含分类、名称、数量、存放地址等
     * @return 操作结果
     * @throws com.solidwaste.common.BusinessException 未登录（401）或尚未完善企业信息
     */
    @PreAuthorize("hasRole('PRODUCER')")
    @PostMapping("/producer/waste/publish")
    public Result<Void> publish(@Valid @RequestBody WastePublishDTO dto) {
        // 归属来自 JWT 换算出的「企业ID」（注意与 update/offline 传 userId 的约定不同）
        wasteService.publish(currentProducerEnterpriseId(), dto);
        return Result.ok("固废信息发布成功", null);
    }

    /**
     * 产生企业修改固废信息
     * <p>
     * 仅允许修改未确认处置方案的固废信息。
     * <p>
     * <b>注意</b>：上面这句是<b>业务意图</b>而非当前实现 —— Service 层只校验归属、不校验状态，
     * 已被接单（status=2）的固废同样能修改成功。若需真正锁定，应在 Service 中补状态判断。
     * <p>
     * <b>注意</b>：本方法传的是<b>用户ID</b>（与 {@link #publish} 传企业ID 不同），
     * 企业ID 的换算在 Service 内部完成。
     * <p>
     * <b>注意</b>：wasteId 来自路径参数，可以是任意值；「固废不存在」抛 500、
     * 「存在但不属于本企业」抛 403，两种提示不同。
     * <p>
     * <b>注意</b>：入参 DTO 同样受 {@code @Valid} 约束，修改时必须整体回传必填字段。
     *
     * @param wasteId 固废信息ID（路径参数）
     * @param dto     修改后的固废信息
     * @return 操作结果
     * @throws com.solidwaste.common.BusinessException 固废信息不存在（code=500）
     * @throws com.solidwaste.common.BusinessException 该固废不属于当前企业（code=403）
     */
    @PreAuthorize("hasRole('PRODUCER')")
    @PutMapping("/producer/waste/{wasteId}")
    public Result<Void> update(@PathVariable Long wasteId, @Valid @RequestBody WastePublishDTO dto) {
        // 这里传的是「用户ID」（JWT 身份），企业ID 的换算与归属比对由 Service 内部完成
        wasteService.update(wasteId, CurrentUserUtil.getUserId(), dto);
        return Result.ok("固废信息修改成功", null);
    }

    /**
     * 产生企业下架固废信息
     * <p>
     * 将固废状态设为「已下架」，下架后不再在公开市场展示。
     * <p>
     * <b>注意</b>：虽然用的是 {@code @DeleteMapping}，但它既不是物理删除也不是逻辑删除，
     * 只是把 status 置 0，记录仍留在表中，公开详情接口依旧能查到。
     * <p>
     * <b>注意</b>：本方法传的是<b>用户ID</b>（与 {@link #publish} 传企业ID 不同），
     * 企业ID 的换算在 Service 内部完成。
     * <p>
     * <b>注意</b>：Service 不校验固废当前状态，处于「处置中(2)」的固废也能被直接下架，
     * 会让在途处置订单指向一条已下架固废。
     * <p>
     * <b>注意</b>：没有对应的「重新上架」接口，下架后只能修改数据库恢复。
     *
     * @param wasteId 固废信息ID（路径参数）
     * @return 操作结果
     * @throws com.solidwaste.common.BusinessException 固废信息不存在（code=500）
     * @throws com.solidwaste.common.BusinessException 该固废不属于当前企业（code=403）
     */
    @PreAuthorize("hasRole('PRODUCER')")
    @DeleteMapping("/producer/waste/{wasteId}")
    public Result<Void> offline(@PathVariable Long wasteId) {
        // 同样传「用户ID」；Service 只校验归属，不校验固废当前状态
        wasteService.offline(wasteId, CurrentUserUtil.getUserId());
        return Result.ok("固废信息已下架", null);
    }

    /**
     * 产生企业查询自己发布的固废列表
     * <p>
     * 支持分页查询，排除已下架的固废。查询范围限定为 JWT 身份对应的企业，
     * <b>不接受客户端传入 producerId</b>（否则可枚举他人固废）。
     * <p>
     * <b>注意</b>：查询范围来自 {@link #currentProducerEnterpriseId()}，
     * 该用户若尚未完善企业信息会直接抛业务异常，而不是返回空列表。
     * <p>
     * <b>注意</b>：page/size 先经 {@code PageUtils} 归一化再交给 Service ——
     * 非法值回落为 1 / 10，超过 100 会被<b>截断为 100 而非报错</b>，前端无法感知参数被改写。
     * <p>
     * <b>注意</b>：过滤条件是 status != 0，已处置(3) 的历史固废仍在列表中；
     * 返回的是 {@link WasteDetailVO}，已补齐 {@code categoryName} 与企业信息
     * （列表页的「分类」列需要它；实体本身只有 categoryId）。
     *
     * @param page 当前页码，默认第1页
     * @param size 每页大小，默认10条
     * @return 分页结果，元素为带分类名的固废 VO
     * @throws com.solidwaste.common.BusinessException 未登录（401）或尚未完善企业信息
     */
    @PreAuthorize("hasRole('PRODUCER')")
    @GetMapping("/producer/waste/list")
    public Result<PageResult<WasteDetailVO>> listByProducer(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        // 企业ID 由 JWT 身份换算而来（不接受客户端传参）；分页参数在下发查询前归一化
        return Result.ok(wasteService.queryByProducer(currentProducerEnterpriseId(),
                PageUtils.normalizePage(page), PageUtils.normalizeSize(size)));
    }

    // ===== 公开接口 =====

    /**
     * 固废信息公开列表（多维筛选）
     * <p>
     * 公开市场接口，任何人都可以浏览。仅展示状态为「待处置」的固废。
     * 支持按名称、分类、城市、危害等级等维度筛选。
     * <p>
     * <b>注意</b>：本接口<b>没有任何鉴权</b>，匿名即可访问；因此返回的企业联系电话、存放地址等
     * 信息对所有人可见，是否脱敏属于业务决策。
     * <p>
     * <b>注意</b>：客户端传入的 status <b>会被强制覆盖为 1</b>，
     * 无法借该字段查询已下架或已处置的固废。
     * <p>
     * <b>注意</b>：DTO 上的 {@code @Valid} 实际不产生任何约束（该类未声明校验注解），
     * 非法筛选值只会导致查不到数据，而不会返回参数错误。
     * <p>
     * <b>注意</b>：page/size 经 {@code PageUtils} 归一化；{@code producerId} 与 {@code region}
     * 两个查询字段不参与过滤，传入无效。
     *
     * @param query 查询条件，包含分页参数和筛选条件
     * @return 分页结果，包含固废详情（含企业名称、分类名称）
     */
    @GetMapping("/public/waste/list")
    public Result<PageResult<WasteDetailVO>> publicList(@Valid WasteQueryDTO query) {
        // 公开接口只显示待处置的固废，强制设置状态为1
        query.setStatus(1);
        // 分页参数统一归一化，避免 size 过大拖垮查询
        query.setPage(PageUtils.normalizePage(query.getPage()));
        query.setSize(PageUtils.normalizeSize(query.getSize()));
        PageResult<WasteDetailVO> result = wasteService.queryList(query);
        // ★ 公开出口必须脱敏：匿名调用方可分页遍历全站固废，原样返回等于开放企业联系方式爬取
        result.getRecords().forEach(WasteController::maskContactPhone);
        return Result.ok(result);
    }

    /**
     * 固废公开详情
     * <p>
     * 查看指定固废的详细信息，包括产生企业信息和分类信息。
     * <p>
     * <b>注意</b>：本接口<b>无鉴权</b>，也<b>不校验固废状态</b> —— 已下架（status=0）的固废
     * 同样能查到，等于下架后仍可通过 URL 枚举访问详情。
     * <p>
     * <b>注意</b>：返回内容包含企业电话与地址，对匿名用户同样可见。
     * <p>
     * <b>注意</b>：只有「固废不存在」会抛异常；关联的企业或分类已被逻辑删除时，
     * 对应字段静默为 null，前端需做空值兜底。
     *
     * @param wasteId 固废信息ID（路径参数）
     * @return 固废详情VO，包含企业名称、分类名称、地址坐标等
     * @throws com.solidwaste.common.BusinessException 固废信息不存在（code=500）
     */
    @GetMapping("/public/waste/{wasteId}")
    public Result<WasteDetailVO> publicDetail(@PathVariable Long wasteId) {
        WasteDetailVO detail = wasteService.getDetail(wasteId);
        // ★ 同上：公开详情同样必须脱敏
        maskContactPhone(detail);
        return Result.ok(detail);
    }

    /**
     * 对固废详情中的企业联系电话做掩码 —— <b>仅供公开接口调用</b>
     * <p>
     * <b>为什么脱敏在 Controller 而不是 Service / VO</b>：{@code getDetail} 与
     * {@code queryList} 同时服务于公开接口与登录后的企业端，而脱敏是<b>出口属性</b>
     * 而非数据属性 —— 登录用户（业务方）需要完整号码才能联系对方。
     * 把它做进 Service 或 VO 会连带把登录端也掩码掉，属于功能倒退。
     * <p>
     * <b>注意</b>：本方法<b>原地修改</b>传入的 VO。公开接口拿到的都是 Service 每次
     * 新建的 VO 实例（{@code toDetailVO}），不存在与缓存共享同一对象的情况，
     * 因此原地修改是安全的；若将来改为缓存 VO 对象，必须改为返回副本。
     *
     * @param detail 固废详情VO，可为 null（Service 抛异常时不会走到这里，防御性处理）
     */
    private static void maskContactPhone(WasteDetailVO detail) {
        if (detail == null) {
            return;
        }
        detail.setContactPhone(DesensitizeUtil.maskPhone(detail.getContactPhone()));
    }

    /**
     * 获取固废分类树（公开接口）
     * <p>
     * 返回嵌套的树形结构，前端用于分类筛选的下拉菜单或级联选择器。
     * 按排序字段升序排列。
     * <p>
     * <b>注意</b>：本接口一次性把<b>全部分类</b>查出后在内存里递归建树（分类表数据量小，可接受）；
     * 分类量级增长后应改为按层级懒加载或加缓存，否则每次请求都要全表扫描。
     * <p>
     * <b>注意</b>：返回 {@code List<Map>} 而不是实体，字段固定为 id / name / code / description /
     * sortOrder，以及<b>仅在存在子节点时</b>才出现的 children，前端必须按「children 可能不存在」解析。
     * <p>
     * <b>注意</b>：只有从 parentId=0 出发可达的节点会出现在结果中；数据成环或父节点已被删除的
     * 「孤儿分类」会被静默丢弃，不报错也不出现在任何层级里。
     *
     * @return 分类树结构，每层包含id、name、code、子分类children
     */
    @GetMapping("/public/category/tree")
    public Result<List<Map<String, Object>>> categoryTree() {
        // 查询所有分类并排序，使用LambdaQueryWrapper按sortOrder升序
        List<WasteCategory> all = wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().orderByAsc(WasteCategory::getSortOrder));
        // 递归构建树形结构，从parentId=0（一级分类）开始
        return Result.ok(buildTree(all, 0L));
    }

    // ===== 管理端：分类管理 =====

    /**
     * 管理端：获取分类列表
     * <p>
     * 返回扁平列表（非树形），用于后台管理表格展示。
     * <p>
     * <b>注意</b>：需要 ROLE_ADMIN；返回<b>全量</b>数据且<b>不分页</b>，
     * 分类数量增长后必须补分页，否则会一次拉出整张表。
     * <p>
     * <b>注意</b>：已逻辑删除的记录被 MyBatis-Plus 自动过滤，无需手写 deleted 条件。
     * <p>
     * <b>注意</b>：返回实体而非 VO，会一并带出继承自 BaseEntity 的
     * createTime / updateTime / createdBy / updatedBy / deleted 等审计字段。
     *
     * @return 所有分类列表，按排序字段升序
     */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/category/list")
    public Result<List<WasteCategory>> adminCategoryList() {
        return Result.ok(wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().orderByAsc(WasteCategory::getSortOrder)));
    }

    /**
     * 管理端：新增固废分类
     * <p>
     * <b>注意</b>：请求体直接绑定实体，<b>没有任何服务端校验</b> —— 名称/编码为空、parentId 指向
     * 不存在的分类、编码重复都会被原样插入；层级合法性与编码唯一性只能由前端或后续补充的校验保证。
     * <p>
     * <b>注意</b>：主键由数据库自增（{@code IdType.AUTO}），请不要依赖客户端传入的 id。
     * <p>
     * <b>注意</b>：审计字段（createTime / createdBy 等）在实体字段为 null 时才会被
     * {@code AuditMetaObjectHandler} 自动填充；请求体若显式传入这些字段，
     * 自动填充会被跳过（strictFill 不覆盖已有值），因此不要把它们开放给客户端。
     * <p>
     * <b>注意</b>：{@code parentId = 0} 表示一级分类（约定的哨兵值，不是 null）。
     *
     * @param category 分类实体，包含名称、编码、父级ID、描述等
     * @return 操作结果
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/category")
    public Result<Void> adminCategoryAdd(@RequestBody WasteCategory category) {
        // 请求体没有服务端校验：parentId 是否存在、编码是否重复、名称是否为空都不检查，直接落库
        wasteCategoryMapper.insert(category);
        return Result.ok("分类添加成功", null);
    }

    /**
     * 管理端：修改固废分类
     * <p>
     * <b>注意</b>：路径上的 id <b>覆盖</b>请求体里的 id（{@code category.setId(id)}），
     * 目的是防止请求体伪造 id 改到别的分类上；调用方不需要在 body 里带 id。
     * <p>
     * <b>注意</b>：{@code updateById} 采用 MyBatis-Plus 默认的<b>非空更新策略</b>
     * （项目未配置 update-strategy），为 null 的字段不会进入 SET 子句，
     * 因此可以做「只传要改的字段」式部分更新；反过来也<b>无法把字段清空为 null</b>，
     * 那需要显式使用 UpdateWrapper 赋值。
     * <p>
     * <b>注意</b>：目标 id 不存在时<b>不会报错</b> —— 影响行数为 0 但本方法仍返回成功提示，
     * 前端会看到「修改成功」而数据毫无变化。
     * <p>
     * <b>注意</b>：把 parentId 改成自身 id 或其后代 id 会造成数据成环，这些节点将从分类树中消失，
     * 本方法不做环检测。
     *
     * @param id       分类ID（路径参数）
     * @param category 修改后的分类信息
     * @return 操作结果
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/admin/category/{id}")
    public Result<Void> adminCategoryUpdate(@PathVariable Long id, @RequestBody WasteCategory category) {
        // 用路径上的 id 覆盖请求体里的 id，防止请求体伪造 id 改到其他分类
        category.setId(id);
        // 非空字段才会进入 SET 子句，因此请求体里没带的字段会保持库中原值
        wasteCategoryMapper.updateById(category);
        return Result.ok("分类修改成功", null);
    }

    /**
     * 管理端：删除固废分类（级联删除子分类）
     * <p>
     * 先删除该分类下的所有子分类，再删除当前分类。
     * 注意：不校验该分类下是否还有固废数据。
     * <p>
     * <b>注意</b>：级联<b>只删一层</b> —— 只处理 parentId 直接等于 id 的子分类，不递归删孙分类。
     * 若存在三层及以上结构，会留下父级已被删除的「孤儿分类」：它们不再出现在分类树里，
     * 但数据仍留在表中。
     * <p>
     * <b>注意</b>：这里的「删除」是<b>逻辑删除</b>（实体基类带 {@code @TableLogic}），
     * 实际执行 UPDATE 置删除位，因此删除一个不存在的 id 不会报错，也不会真正释放行。
     * <p>
     * <b>注意</b>：两条删除语句<b>没有包在同一个事务里</b>，若子分类删完而当前分类删除失败，
     * 会留下父级仍在、子级已消失的中间状态。
     * <p>
     * <b>注意</b>：删除后引用该分类的固废不会同步更新，其 categoryId 将指向已删除分类，
     * 详情接口中分类名称会查不到（为 null）。
     *
     * @param id 分类ID（路径参数）
     * @return 操作结果
     */
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/admin/category/{id}")
    public Result<Void> adminCategoryDelete(@PathVariable Long id) {
        // 查询所有子分类
        List<WasteCategory> children = wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().eq(WasteCategory::getParentId, id));
        // 先删除子分类
        for (WasteCategory child : children) {
            wasteCategoryMapper.deleteById(child.getId());
        }
        // 再删除当前分类
        wasteCategoryMapper.deleteById(id);
        return Result.ok("分类已删除", null);
    }

    /**
     * 递归构建分类树结构
     * <p>
     * 将扁平的分类列表转换为嵌套的树形结构，前端用于级联选择器或树形菜单展示。
     * <p>
     * <b>注意</b>：时间复杂度为 O(层数 × 分类数) —— 每递归一层都会完整遍历一次入参列表；
     * 分类数量大时应先按 parentId 分组（Map）再建树。
     * <p>
     * <b>注意</b>：{@code parentId} 由本方法内部递归传入，首次调用固定为 {@code 0L}；
     * 只有从 0 出发可达的节点会被输出，成环或父节点已删除的孤儿节点被静默丢弃。
     * <p>
     * <b>注意</b>：排序依赖入参 {@code all} 的顺序（上游已按 sortOrder 升序查出），
     * 本方法自身<b>不排序</b>；若换个无序来源调用，树的展示顺序会变得不稳定。
     * <p>
     * <b>注意</b>：节点用 {@code LinkedHashMap} 保证字段顺序为 id / name / code / description /
     * sortOrder / children，且 children <b>仅在非空时</b>才写入，前端需按「可能不存在」处理。
     * <p>
     * <b>注意</b>：{@code c.getParentId()} 为 null 会在比较处抛 NPE（{@code null.equals(...)}），
     * 因此要求分类表的 parentId 列非空。
     *
     * @param all      所有分类的扁平列表
     * @param parentId 当前层级的父分类ID，0表示根节点
     * @return 当前层级下的分类节点列表，包含id、name、code、description、sortOrder及子节点children
     */
    private List<Map<String, Object>> buildTree(List<WasteCategory> all, Long parentId) {
        List<Map<String, Object>> nodes = new ArrayList<>();
        // 每一层都完整扫描一次全量列表，用 parentId 相等筛出本级节点 —— 分类表数据量小，用简单实现换可读性
        for (WasteCategory c : all) {
            if (c.getParentId().equals(parentId)) {
                Map<String, Object> node = new LinkedHashMap<>();
                node.put("id", c.getId());
                node.put("name", c.getCategoryName());
                node.put("code", c.getCategoryCode());
                node.put("description", c.getDescription());
                node.put("sortOrder", c.getSortOrder());
                // 以当前节点的 id 作为下一层的 parentId 递归展开，天然支持任意层级
                List<Map<String, Object>> children = buildTree(all, c.getId());
                // 没有子节点时不写 children 字段（而不是写空数组），前端以「字段是否存在」判断叶子节点
                if (!children.isEmpty()) {
                    node.put("children", children);
                }
                nodes.add(node);
            }
        }
        return nodes;
    }
}
