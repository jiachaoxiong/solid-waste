package com.solidwaste.enterprise.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.common.enums.CityGeoEnum;
import com.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * 产生企业服务实现
 * <p>
 * 提供产生企业信息的增删改查功能，核心特性：
 * <ul>
 *   <li><b>事务管理</b>：更新操作使用 @Transactional 确保数据一致性</li>
 *   <li><b>审核重置</b>：每次更新企业信息后自动将审核状态重置为待审核(0)，
 *       确保修改后的企业信息经过管理员重新审核</li>
 *   <li><b>新增/更新合一</b>：updateEnterprise 方法同时支持首次创建和后续更新</li>
 * </ul>
 * <p>
 * 与处置企业服务不同，当前版本产生企业未使用 Redis 缓存，
 * 每次查询直接从 MySQL 读取。
 * <p>
 * <b>关键约定（两个 ID 不能混用）</b>：
 * <ul>
 *   <li>{@link ProducerEnterprise#getUserId()} 是<b>用户ID</b>，来自 JWT，是"谁的资料"的定位条件；</li>
 *   <li>{@link ProducerEnterprise#getId()} 是<b>企业ID</b>，是其他业务表（固废、订单）引用的外键值。</li>
 *   <li>本类中按 userId 查询用于"查自己"，按 id 查询用于"看别人"，两者都出现，切勿互换。</li>
 * </ul>
 * <p>
 * <b>审核状态约定</b>：0-待审 / 1-已通过 / 2-已驳回；本类只负责把状态<b>重置为 0</b>，
 * 通过/驳回由管理端 {@code AdminEnterpriseController} 写入。
 * <p>
 * <b>注意</b>：本实现<b>无缓存</b>，因此不存在"改了资料但页面还是旧数据"的问题；
 * 也正因为无缓存，{@code getCurrentEnterprise} 在资料未完善时会直接抛异常而不是返回 null。
 */
@Service
@RequiredArgsConstructor
public class ProducerEnterpriseServiceImpl implements ProducerEnterpriseService {

    private final ProducerEnterpriseMapper producerMapper;

    /**
     * 根据用户ID获取当前产生企业信息
     * <p>
     * 通过 LambdaQueryWrapper 构建查询条件，根据 userId 查询关联的产生企业记录。
     * 如果用户尚未完善企业信息，抛出异常通知前端引导用户完善。
     * <p>
     * 注意：入参是 <b>用户ID</b>（JWT 身份）而不是企业ID；若误传企业ID，
     * 查询条件会变成"user_id = 某个企业主键"，结果通常是查不到数据并抛出"企业信息未完善"，
     * 这种"提示与实际原因不符"的现象很容易被误判为数据丢失。
     *
     * @param userId 用户ID
     *                —— 由 Controller 从 JWT 取（{@code CurrentUserUtil.getUserId()}），不可为 null
     * @return 产生企业信息（包含基本信息、行业类型等）
     *         —— 非 null
     * @throws BusinessException 当企业信息尚未完善时抛出
     *         （资料不存在；也可能是 userId 传错）
     */
    @Override
    public ProducerEnterprise getCurrentEnterprise(Long userId) {
        // 按 user_id 唯一检索"当前账号的企业资料"；selectOne 要求至多一条，脏数据（同账号多条）会抛异常
        ProducerEnterprise enterprise = producerMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, userId));
        if (enterprise == null) {
            // 未完善资料属于正常的业务分支，用明确的提示引导前端跳转到企业信息填写页
            throw new BusinessException("企业信息未完善，请先完善企业信息");
        }
        return enterprise;
    }

    /**
     * 更新产生企业信息（事务操作）
     * <p>
     * 支持两种模式：
     * <ol>
     *   <li><b>新增</b>：用户首次完善企业信息，创建新记录，审核状态设为待审(0)</li>
     *   <li><b>修改</b>：更新已有企业信息，审核状态重置为待审(0)，
     *       使用 BeanUtil.copyProperties 跳过 id/userId/createTime 字段避免覆盖关键数据</li>
     * </ol>
     * <p>
     * 使用 @Transactional 确保操作原子性。
     * <p>
     * 注意：本方法<b>没有</b>乐观锁/唯一索引保护，同一账号的两个并发首次提交可能各自插入一条记录，
     * 之后所有 {@code selectOne} 都会因多结果而报错；如需强约束应在表上加 user_id 唯一索引。
     * <p>
     * 注意：{@code copyProperties} 不做"忽略 null"，DTO 中未提交的可选字段会把库中原值覆盖为 null。
     *
     * @param userId 用户ID
     *                —— 不可为 null：用于决定新增还是更新，并在新增时写入实体
     * @param dto    企业信息 DTO
     *                —— 由 {@code @Valid} 保证必填项非空，不可为 null
     */
    @Override
    @Transactional
    public void updateEnterprise(Long userId, ProducerEnterpriseDTO dto) {
        // 先按用户ID定位已有资料，实现"新增/更新合一"：有则改、无则建
        ProducerEnterprise enterprise = producerMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, userId));
        if (enterprise == null) {
            // 首次完善企业信息——创建新记录
            enterprise = new ProducerEnterprise();
            // 归属由服务端写入，绝不从 DTO 取（DTO 中刻意没有 userId），避免伪造企业归属
            enterprise.setUserId(userId);
            // 坐标与省份单独处理（见 applyLocationDefaults），因此从拷贝中排除
            BeanUtil.copyProperties(dto, enterprise, "longitude", "latitude");
            enterprise.setAuditStatus(0); // 新企业设为待审核
            applyLocationDefaults(enterprise, dto, null, null);
            // createTime/updateTime/createdBy 由 MyBatis-Plus 的 MetaObjectHandler 自动填充，此处无需手工赋值
            producerMapper.insert(enterprise);
        } else {
            // 更新已有企业信息——跳过 id/userId/createTime 避免覆盖关键字段
            // id 被覆盖会把数据写到别的行；userId 被覆盖等于把企业"过户"给他人；
            // createTime 被覆盖会让注册时间失去审计意义，三者都必须排除
            // 坐标同样排除：表单里没有这两个输入框，交给 copyProperties 会把库中原值冲成 null
            BigDecimal originLng = enterprise.getLongitude();
            BigDecimal originLat = enterprise.getLatitude();
            BeanUtil.copyProperties(dto, enterprise, "id", "userId", "createTime", "longitude", "latitude");
            enterprise.setAuditStatus(0); // 修改后需重新审核
            applyLocationDefaults(enterprise, dto, originLng, originLat);
            producerMapper.updateById(enterprise);
        }
    }

    /**
     * 补齐经纬度与省份 —— 这两个字段前端表单里没有，只能由服务端推导
     * <p>
     * <b>优先级：DTO 显式传入 &gt; 库中原值 &gt; 按「所在城市」推导。</b>
     * <ul>
     *   <li>为什么不能"有城市就用城市坐标"：{@link CityGeoEnum} 给的是<b>城市中心点</b>，
     *       同城两端会算出 0 公里。它只能用于<b>填补空缺</b>，
     *       绝不能覆盖种子数据/将来由地图选点写入的精确坐标。</li>
     *   <li>省份沿用同一次推导：统计模块的「地区分布」是拿 {@code province} 与
     *       {@code {"北京","天津","河北"}} <b>等值匹配</b>的，省份为空的企业在任何地区都不计入
     *       —— 而前端表单只提交「所在城市」，所以这里必须由城市反查补上。</li>
     * </ul>
     *
     * @param target    待落库的企业实体（已被 copyProperties 填充，但坐标/省份字段被排除在外）
     * @param dto       请求体，用于识别调用方是否显式指定了坐标
     * @param originLng 更新场景下库中的原经度（新建时为 null）
     * @param originLat 更新场景下库中的原纬度（新建时为 null）
     */
    private void applyLocationDefaults(ProducerEnterprise target, ProducerEnterpriseDTO dto,
                                       BigDecimal originLng, BigDecimal originLat) {
        BigDecimal lng = dto.getLongitude() != null ? dto.getLongitude() : originLng;
        BigDecimal lat = dto.getLatitude() != null ? dto.getLatitude() : originLat;

        CityGeoEnum geo = CityGeoEnum.resolve(target.getCity());
        if (geo != null) {
            // 缺任意一个都视为"没有坐标"：经纬度必须成对，半对毫无意义
            if (lng == null || lat == null) {
                lng = geo.getLongitude();
                lat = geo.getLatitude();
            }
            // 省份**一律以城市反查为准**（即使调用方传了值）：该字段前端根本没有输入框，
            // 传入值不可信；而统计模块是拿 province 与 {"北京","天津","河北"} 精确等值匹配的，
            // 传成"北京市"（带后缀）就会被静默漏算 —— 这里顺手把口径统一掉。
            target.setProvince(geo.getProvinceName());
        }

        target.setLongitude(lng);
        target.setLatitude(lat);
    }

    /**
     * 根据ID查询企业公开信息
     * <p>
     * 适用于其他用户查看产生企业的基本信息和行业类型。
     * <p>
     * 注意：入参是 <b>企业ID</b>（实体主键），不是用户ID；本方法<b>不做归属校验</b>，
     * 属于"公开信息"语义 —— 任何已登录用户都能查询任意企业的资料（含联系人电话）。
     *
     * @param id 企业ID
     *           —— t_producer_enterprise 主键，不可为 null
     * @return 产生企业信息
     *         —— 非 null
     * @throws BusinessException 当企业不存在时抛出
     */
    @Override
    public ProducerEnterprise getEnterpriseById(Long id) {
        // selectById 由 MyBatis-Plus 自动追加逻辑删除条件 deleted = 0，已删除的企业按"不存在"处理
        ProducerEnterprise enterprise = producerMapper.selectById(id);
        if (enterprise == null) {
            throw new BusinessException("企业不存在");
        }
        return enterprise;
    }

    /**
     * 管理端审核产生企业（通过 / 驳回）
     * <p>
     * 直接按<b>产生企业表主键</b>定位记录并覆盖写 {@code auditStatus}，不做任何"猜类型"的探测，
     * 因此不存在"审错企业"的可能（详见接口方法注释中的 id 冲突说明）。
     * <p>
     * <b>为什么这里不需要清缓存</b>：本实现类<b>完全没有使用 Redis 缓存</b>
     * （类注释已说明"当前版本产生企业未使用 Redis 缓存"），所以审核结果下一次查询就能读到，
     * 不存在处置企业那边"缓存了旧 auditStatus"的问题。
     * 若将来给产生企业加上 {@code @Cacheable}，<b>必须同步在此处补缓存清除</b>。
     * <p>
     * <b>为什么不加 @Transactional</b>：本方法只有"一次查询 + 一次更新"，
     * {@code updateById} 单语句本身就是原子的；不开启事务反而让写库立即提交，
     * 避免出现"事务未提交但缓存已清"的窗口（与处置企业审核保持一致的取舍）。
     *
     * @param id     产生企业ID（t_producer_enterprise 主键）
     * @param status 目标审核状态（APPROVED / REJECTED）
     * @return {@code true} 表示企业存在且已更新；{@code false} 表示企业不存在（未做任何写入）
     */
    @Override
    public boolean auditEnterprise(Long id, AuditStatusEnum status) {
        // selectById 自带逻辑删除条件：已删除的企业视为"不存在"，不会被审核
        ProducerEnterprise enterprise = producerMapper.selectById(id);
        if (enterprise == null) {
            // 返回 false 而不是抛异常：企业可能刚被删除，属于正常业务分支，不是系统错误
            return false;
        }
        // 用枚举 code 而非字面量，避免状态码含义变更时遗漏此处
        enterprise.setAuditStatus(status.getCode());
        producerMapper.updateById(enterprise);
        return true;
    }
}
