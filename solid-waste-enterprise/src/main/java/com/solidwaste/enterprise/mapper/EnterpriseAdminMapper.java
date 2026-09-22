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
 *
 * @author solid-waste
 */
@Mapper
public interface EnterpriseAdminMapper {

    /**
     * 合并分页查询企业列表（产生企业 + 处置企业）
     * <p>
     * 分页由 MyBatis-Plus 分页插件自动完成：方法首个参数为 {@link IPage} 即可。
     *
     * @param page        分页参数（页码、每页条数）
     * @param auditStatus 审核状态筛选（0:待审 1:已通过 2:已驳回），null 表示全部
     * @return 分页结果，每行是以字段名为 key 的 Map（字段名已按前端约定命名）
     */
    @Select("<script>"
            // 产生企业：处置企业特有的两列以 NULL 占位，保证 UNION 两侧列数一致
            + "SELECT 'PRODUCER' AS `type`, id, enterprise_name AS name, credit_code AS creditCode, "
            + "       city, industry_type AS industryType, "
            + "       NULL AS disposalMethod, NULL AS annualCapacity, "
            + "       contact_person AS contactPerson, contact_phone AS contactPhone, "
            + "       address, audit_status AS auditStatus, create_time AS registerTime "
            + "  FROM t_producer_enterprise WHERE deleted = 0 "
            + "  <if test='auditStatus != null'> AND audit_status = #{auditStatus} </if>"
            + "UNION ALL "
            // 处置企业：产生企业特有的 industryType 以 NULL 占位
            + "SELECT 'DISPOSER' AS `type`, id, enterprise_name AS name, credit_code AS creditCode, "
            + "       city, NULL AS industryType, "
            + "       disposal_types AS disposalMethod, disposal_capacity AS annualCapacity, "
            + "       contact_person AS contactPerson, contact_phone AS contactPhone, "
            + "       address, audit_status AS auditStatus, create_time AS registerTime "
            + "  FROM t_disposer_enterprise WHERE deleted = 0 "
            + "  <if test='auditStatus != null'> AND audit_status = #{auditStatus} </if>"
            // registerTime 为 NULL 的记录排在最后；同时间再按 id 倒序保证顺序稳定
            + "ORDER BY registerTime DESC, id DESC "
            + "</script>")
    IPage<Map<String, Object>> selectMergedEnterprisePage(IPage<Map<String, Object>> page,
                                                          @Param("auditStatus") Integer auditStatus);
}
