package com.solidwaste.enterprise.controller;

import com.solidwaste.common.BusinessException;
import com.solidwaste.common.Result;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.common.util.DesensitizeUtil;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 公开企业信息控制器 —— 为前台企业详情页提供统一接口
 * <p>
 * 无需登录即可访问的企业公开信息查询接口。
 * 通过 URL 路径中的 type 参数区分产生企业(producer)和处置企业(disposer)，
 * 返回统一的 Map 结构，便于前端企业详情页使用。
 * <p>
 * 接口路径前缀：/api/public/enterprise，公开访问，无需任何权限。
 * <p>
 * <b>为什么单独开一个公开接口</b>：{@code ProducerController} / {@code DisposerController} 上的
 * {@code @PreAuthorize} 要求登录且角色匹配，未登录用户（访客浏览企业详情页）无法调用；
 * 且两个控制器返回的是<b>实体对象</b>（含 licenseUrl、status 等内部字段）。
 * 这里改为手工挑选字段放进 Map，只暴露公开信息。
 * <p>
 * <b>关键约定与注意点</b>：
 * <ul>
 *   <li><b>不复用 Service</b>：直接注入 Mapper 查询，因此<b>绕过了处置企业的 Redis 缓存</b>
 *       （每次访问都查库），同时也绕过了"企业不存在"的统一封装。</li>
 *   <li><b>只暴露已通过审核的企业</b>（本次新增）：此前本接口<b>不校验审核状态</b> ——
 *       待审核(0) 甚至已驳回(2) 的企业只要 id 存在就能被匿名查到，
 *       公开页面上会出现未经审核的企业资料，等于把审核环节的结论直接绕过。
 *       现统一走 {@link AuditStatusEnum#isApproved}，未通过审核一律按「不存在」处理
 *       （与不存在返回同一条提示，避免通过报错差异探测企业是否存在）。</li>
 *   <li><b>type 大小写敏感</b>：只认小写 {@code producer} / {@code disposer}（使用 equals 比较），
 *       传入 "PRODUCER" 会走到"不支持的企业类型"分支。</li>
 *   <li><b>联系人手机号已脱敏</b>：本接口匿名可访问，原样返回等于开放批量爬取，
 *       因此经 {@link DesensitizeUtil#maskPhone} 掩码为「前 3 后 4」。
 *       登录后的企业端 / 管理端接口<b>不脱敏</b> —— 业务方需要完整号码才能联系对方。</li>
 *   <li><b>两个 Mapper 都是 BaseMapper</b>：{@code selectById} 自带逻辑删除条件，
 *       已删除企业返回"企业不存在"。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/public/enterprise")
@RequiredArgsConstructor
public class PublicEnterpriseController {

    /** 产生企业 Mapper（直接查库，本接口为公开只读，不走 Service 缓存） */
    private final ProducerEnterpriseMapper producerEnterpriseMapper;
    /** 处置企业 Mapper（直接查库，同上，因此不会命中 disposal 侧的 Redis 缓存） */
    private final DisposerEnterpriseMapper disposerEnterpriseMapper;

    /**
     * 获取企业公开详情
     * <p>
     * 根据企业类型和ID查询企业的公开信息。产生企业和处置企业返回的字段略有不同：
     * 处置企业额外包含处置方式(disposalMethod)、年处置能力(annualCapacity)等字段。
     * <p>
     * 注意：{@code type} 与 {@code id} 是<b>两个独立维度</b> —— id 只是"该类型表内的主键"，
     * 因此 producer/1 与 disposer/1 指向的是两家不同的企业，前端跳转时必须同时带上 type，
     * 只带 id 会打开错误的详情页。
     * <p>
     * 注意：本方法不返回 {@code status}/{@code auditStatus}，也未按审核状态过滤，
     * 未通过审核的企业同样可被查询到。
     * <p>
     * 注意：企业不存在与类型不支持都会抛业务异常，由全局异常处理器统一转为响应体，
     * 调用方拿到的 HTTP 状态仍是 200，需按业务码判断。
     *
     * @param type 企业类型（"producer" 或 "disposer"）
     *             —— 小写且大小写敏感，为空或其它取值时抛出"不支持的企业类型"
     * @param id   企业ID
     *             —— 对应类型表内的主键（不是用户ID），不可为 null
     * @return 企业公开信息（Map 结构，字段因类型而异）
     *         —— description/qualification 目前为占位符 "-"
     * @throws BusinessException 当企业不存在或类型不支持时抛出
     */
    @GetMapping("/{type}/{id}")
    public Result<Map<String, Object>> getEnterprise(
            @PathVariable String type,
            @PathVariable Long id) {
        // 手工挑选字段组装 Map，避免把实体的全部字段（含 licenseUrl 等）直接暴露给匿名用户
        Map<String, Object> result = new HashMap<>();

        if ("producer".equals(type)) {
            // 查询产生企业的公开信息
            // 常量在前比较，防止 type 为 null 时空指针
            ProducerEnterprise e = producerEnterpriseMapper.selectById(id);
            // ★ 只暴露已通过审核的企业：未审核/已驳回的企业资料不应出现在公开页面上。
            //   与「不存在」返回同一条提示，避免通过报错差异探测某个 id 的企业是否存在。
            if (e == null || !AuditStatusEnum.isApproved(e.getAuditStatus())) {
                throw new BusinessException("企业不存在");
            }
            result.put("id", e.getId());
            result.put("name", e.getEnterpriseName());
            // 用大写常量标识类型，与前端约定的枚举保持一致（入参是小写，出参是大写）
            result.put("type", "PRODUCER");
            result.put("creditCode", e.getCreditCode());
            result.put("industryType", e.getIndustryType());
            result.put("province", e.getProvince());
            result.put("city", e.getCity());
            result.put("address", e.getAddress());
            result.put("contactPerson", e.getContactPerson());
            // ★ 公开接口必须脱敏：匿名调用方可用脚本遍历 id 批量爬取全部企业联系方式
            result.put("contactPhone", DesensitizeUtil.maskPhone(e.getContactPhone()));
            result.put("description", "-");  // 暂未实现企业简介字段
        } else if ("disposer".equals(type)) {
            // 查询处置企业的公开信息（包含处置能力和废物类型等特有字段）
            DisposerEnterprise e = disposerEnterpriseMapper.selectById(id);
            // ★ 同上：未通过审核的处置企业不应对外暴露
            if (e == null || !AuditStatusEnum.isApproved(e.getAuditStatus())) {
                throw new BusinessException("企业不存在");
            }
            result.put("id", e.getId());
            result.put("name", e.getEnterpriseName());
            result.put("type", "DISPOSER");
            result.put("creditCode", e.getCreditCode());
            result.put("industryType", "固废处置");  // 处置企业固定行业类型
            result.put("province", e.getProvince());
            result.put("city", e.getCity());
            result.put("address", e.getAddress());
            result.put("contactPerson", e.getContactPerson());
            // ★ 同上：处置企业的联系方式同样必须脱敏
            result.put("contactPhone", DesensitizeUtil.maskPhone(e.getContactPhone()));
            // disposalTypes 一列同时充当"处置方式"与"可处置废物类型"两个字段，语义偏弱，见实体注释
            result.put("disposalMethod", e.getDisposalTypes());
            result.put("wasteTypes", e.getDisposalTypes());
            result.put("annualCapacity", e.getDisposalCapacity());  // 年处置能力(吨)
            result.put("qualification", "-");  // 暂未实现资质信息
            result.put("description", "-");    // 暂未实现企业简介字段
        } else {
            // 白名单式分支：既不匹配 producer 也不匹配 disposer 的输入一律拒绝，
            // 避免前端拼错 type 时静默返回空对象而难以排查
            throw new BusinessException("不支持的企业类型");
        }
        return Result.ok(result);
    }
}
