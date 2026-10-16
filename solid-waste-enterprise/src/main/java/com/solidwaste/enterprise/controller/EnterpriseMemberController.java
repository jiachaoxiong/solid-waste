package com.solidwaste.enterprise.controller;

import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.enterprise.dto.EnterpriseMemberDTO;
import com.solidwaste.enterprise.service.EnterpriseMemberService;
import com.solidwaste.enterprise.vo.EnterpriseMemberVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 企业成员接口 —— 一家企业多个员工账号
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>类级 {@code @PreAuthorize("hasAnyRole('PRODUCER','DISPOSER')")}</b>：只有企业侧的两类
 *       账号能访问。管理员（ADMIN）不属于任何企业，放进来只会得到"未关联任何企业"的业务错误，
 *       不如在入口就拒绝（也不会被 {@code AiControllerTest} 那种白名单用例放过）。</li>
 *   <li><b>操作人一律取自 JWT</b>（{@link CurrentUserUtil#getUserId()}），
 *       方法签名里<b>没有</b>企业ID或操作人ID参数 —— 越权指定企业这件事在接口层面就不可能发生。</li>
 *   <li><b>"移除成员"用 DELETE，但语义是停用</b>：记录保留、记忆与审计不丢。
 *       用 DELETE 是为了让前端语义自然（"把人从这个列表里去掉"）。</li>
 *   <li><b>无分页</b>：一家企业的员工数远小于分页阈值，分页只会让前端多一层
 *       "翻页也看不到全部"的困惑。</li>
 *   <li><b>权限不足返回业务码 403、HTTP 仍是 200</b>：见 {@code GlobalExceptionHandler}
 *       —— 全项目的业务异常都走 HTTP 200 + {@code Result.code}，前端按 code 判断。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/enterprise/members")
@PreAuthorize("hasAnyRole('PRODUCER','DISPOSER')")
@RequiredArgsConstructor
public class EnterpriseMemberController {

    private final EnterpriseMemberService enterpriseMemberService;

    /**
     * 本企业成员列表（含归属账号与已停用成员）
     */
    @GetMapping
    public Result<List<EnterpriseMemberVO>> list() {
        return Result.ok(enterpriseMemberService.listMembers(CurrentUserUtil.getUserId()));
    }

    /**
     * 按用户名添加成员（该账号会被加入<b>当前登录账号所属</b>的企业）
     */
    @PostMapping
    public Result<EnterpriseMemberVO> add(@Valid @RequestBody EnterpriseMemberDTO dto) {
        EnterpriseMemberVO member = enterpriseMemberService.addMember(CurrentUserUtil.getUserId(), dto);
        return Result.ok("成员添加成功", member);
    }

    /**
     * 停用成员（保留记录与历史记忆、转交审计）
     *
     * @param userId 被停用成员的用户ID
     */
    @DeleteMapping("/{userId}")
    public Result<Void> disable(@PathVariable Long userId) {
        enterpriseMemberService.disableMember(CurrentUserUtil.getUserId(), userId);
        return Result.ok("成员已停用", null);
    }
}
