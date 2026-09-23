package com.solidwaste.enterprise.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;

/**
 * 企业管理端专用 Mapper —— 跨「产生企业 / 处置企业」两张表的合并查询。
 * <p>
 * <b>为什么需要它（P1-4）</b>：管理端企业列表需要把两张表合并后统一按注册时间倒序分页。
 * 原实现是「分别全量查询 → 内存合并排序 → subList 切页」，数据量增长后会退化为
 * 全表扫描 + 大对象内存排序，且 total 只能靠内存列表长度得出。
 * <p>
 * 这里改为 <b>UNION ALL + 数据库分页</b>：由 MyBatis-Plus 的
 * {@code PaginationInnerInterceptor} 自动改写为 LIMIT 并生成 count 查询，
 * 应用侧不再持有全量数据。
 * <p>
 * 注意：两张表的企业 ID 各自独立自增，因此 {@code id} 在合并结果中<b>不唯一</b>，
 * 调用方需结合 {@code type} 字段才能定位唯一企业。
 * <p>
 * <b>写 UNION 查询时的四条硬约束（改动本文件前必读）</b>：
 * <ol>
 *   <li><b>列数、列序、别名必须两侧完全一致</b>：UNION 按<b>位置</b>而不是按列名对齐，
 *       某侧少一列或多一列会直接抛 SQL 语法/列数不匹配错误；
 *       两侧都有的列取同一别名，某侧没有的列用 {@code NULL} 占位（如产生企业无 annualCapacity）。</li>
 *   <li><b>用 UNION ALL 而非 UNION</b>：两张表的企业本来就互不重复，去重只会白白多一次排序/临时表开销。</li>
 *   <li><b>{@code type} 是 MySQL 保留字</b>，所以要写成 {@code `type`}；
 *       同理别名 {@code name} 等建议保持现状，避免与列名冲突。</li>
 *   <li><b>不能保留手写的 LIMIT/OFFSET</b>：分页交给 MyBatis-Plus 的分页插件，
 *       自己写 LIMIT 会和插件改写出来的 LIMIT 叠加，得到错误结果。</li>
 * </ol>
 * <p>
 * <b>分页插件的行为</b>：插件会把整条 UNION 语句包成子查询再加 LIMIT，并另外生成一条
 * {@code SELECT COUNT(*) FROM (...)} 用于统计 total；外层 {@code ORDER BY} 会被保留在子查询内，
 * 因此排序结果在分页时是稳定的（同 registerTime 时再按 id 倒序兜底）。
 * <p>
 * <b>注意</b>：{@code deleted = 0} 是<b>手写</b>在两段 SELECT 里的（插件生成的 count 也包含它），
 * 因为逻辑删除只对 MyBatis-Plus 自动生成的 SQL 生效，注解 SQL 不受其保护。
 * <p>
 * <b>注意</b>：本注解没有 XML 文件，{@code <script>} 标签是让注解 SQL 支持 {@code <if>} 动态标签的前提，
 * 删掉它会导致 {@code <if>} 被当成普通文本发送给数据库而报语法错误。
 *
 * @author solid-waste
 */
@Mapper
public interface EnterpriseAdminMapper {

    /**
     * 合并分页查询企业列表（产生企业 + 处置企业）
     * <p>
     * 分页由 MyBatis-Plus 分页插件自动完成：方法首个参数为 {@link IPage} 即可。
     * <p>
     * 注意：{@code page} 必须是<b>第一个参数</b>，否则插件无法识别，查询会退化为"全量返回后再由应用丢弃"，
     * 即失去 P1-4 优化的意义。
     * <p>
     * 注意：返回的每行是数据库列名到值的映射，字段值与前端约定如下 ——
     * {@code type}（PRODUCER/DISPOSER）、{@code id}、{@code name}、{@code creditCode}、{@code city}、
     * {@code industryType}（处置企业为 null）、{@code disposalMethod}/{@code annualCapacity}
     * （仅处置企业有值）、{@code contactPerson}、{@code contactPhone}、{@code address}、
     * {@code auditStatus}、{@code registerTime}（来自 create_time）。
     * <p>
     * 注意：{@code id} 在两表间可能重复，前端列表 key 必须使用 type + id。
     *
     * @param page        分页参数（页码、每页条数）
     *                    —— 必须作为第一个参数传入且不可为 null；插件会向其回填 total 与 records
     * @param auditStatus 审核状态筛选（0:待审 1:已通过 2:已驳回），null 表示全部
     *                    —— 通过 {@code #{}} 预编译赋值，不存在 SQL 注入风险
     * @return 分页结果，每行是以字段名为 key 的 Map（字段名已按前端约定命名）
     */
    @Select("<script>"
            // 产生企业：处置企业特有的两列以 NULL 占位，保证 UNION 两侧列数一致
            // 列顺序（共13列）：type, id, name, creditCode, city, industryType,
            //                  disposalMethod, annualCapacity, contactPerson, contactPhone,
            //                  address, auditStatus, registerTime —— 两侧必须严格对齐
            + "SELECT 'PRODUCER' AS `type`, id, enterprise_name AS name, credit_code AS creditCode, "
            // 城市直接取用；产业结构不同：产生企业有 industry_type，处置企业以 NULL 占位
            + "       city, industry_type AS industryType, "
            // 处置能力相关列产生企业没有，用 NULL 占位（类型也会被推断为 NULL，UNION 允许）
            + "       NULL AS disposalMethod, NULL AS annualCapacity, "
            + "       contact_person AS contactPerson, contact_phone AS contactPhone, "
            // registerTime 统一取 create_time，作为合并列表的排序依据
            + "       address, audit_status AS auditStatus, create_time AS registerTime "
            // deleted = 0 必须手写：注解 SQL 不受 MyBatis-Plus 逻辑删除的自动拼接保护
            + "  FROM t_producer_enterprise WHERE deleted = 0 "
            // <if> 动态标签：auditStatus 为 null 时整段不拼接，即"全部状态"
            + "  <if test='auditStatus != null'> AND audit_status = #{auditStatus} </if>"
            // UNION ALL 而非 UNION：两表企业天然不重复，去重只会增加排序开销
            + "UNION ALL "
            // 处置企业：产生企业特有的 industryType 以 NULL 占位
            + "SELECT 'DISPOSER' AS `type`, id, enterprise_name AS name, credit_code AS creditCode, "
            + "       city, NULL AS industryType, "
            // 处置企业用 disposal_types / disposal_capacity 顶替前一段的两个 NULL 位
            + "       disposal_types AS disposalMethod, disposal_capacity AS annualCapacity, "
            + "       contact_person AS contactPerson, contact_phone AS contactPhone, "
            + "       address, audit_status AS auditStatus, create_time AS registerTime "
            + "  FROM t_disposer_enterprise WHERE deleted = 0 "
            + "  <if test='auditStatus != null'> AND audit_status = #{auditStatus} </if>"
            // registerTime 为 NULL 的记录排在最后；同时间再按 id 倒序保证顺序稳定
            // ORDER BY 作用于 UNION 的最终结果集，MySQL 会先合并再排序（无法用索引完全避免）
            + "ORDER BY registerTime DESC, id DESC "
            + "</script>")
    IPage<Map<String, Object>> selectMergedEnterprisePage(IPage<Map<String, Object>> page,
                                                          @Param("auditStatus") Integer auditStatus);
}
