package com.solidwaste.ai.controller;

import com.solidwaste.ai.chat.ChatService;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import com.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.solidwaste.ai.entity.KnowledgeBase;
import com.solidwaste.ai.entity.KnowledgeDocument;
import com.solidwaste.ai.knowledge.KnowledgeService;
import com.solidwaste.common.RateLimitExceededException;
import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.common.util.RedisRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * AI 功能 REST 控制器 —— 智能客服 + 知识库管理
 * <p>
 * 提供两类接口：
 * <ul>
 *   <li><b>公开接口</b>（/api/public/ai/chat）：无需登录即可使用 AI 智能客服对话</li>
 *   <li><b>管理接口</b>（/api/admin/knowledge-base/**）：需要管理员权限，管理知识库和文档</li>
 * </ul>
 * <p>
 * 使用 @RestController 注解表示所有方法返回值自动序列化为 JSON，
 * @RequiredArgsConstructor 通过 Lombok 生成构造器注入。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AiController {

    /** 匿名 AI 对话限流：单个 IP 在窗口内允许的最大请求数 */
    private static final int ANON_CHAT_LIMIT = 20;

    /** 匿名 AI 对话限流窗口 */
    private static final Duration ANON_CHAT_WINDOW = Duration.ofMinutes(1);

    /** 匿名 AI 对话限流 key 前缀 */
    private static final String ANON_CHAT_KEY_PREFIX = "rate:ai:chat:";

    private final ChatService chatService;
    private final KnowledgeService knowledgeService;
    private final RedisRateLimiter rateLimiter;

    /**
     * 解析调用方用户ID —— 优先取 JWT 身份，匿名访问时返回 0
     * <p>
     * 本接口是公开接口（未登录也能用），因此不能强制登录；
     * 但只要携带了有效 Token，就必须使用 Token 中的身份，
     * <b>不能接受客户端传入的 userId</b>（否则可冒用他人会话历史）。
     *
     * @return 当前登录用户ID，匿名时返回 0
     */
    private Long currentUserIdOrAnonymous() {
        Long userId = CurrentUserUtil.getUserIdOrNull();
        return userId == null ? 0L : userId;
    }

    /**
     * AI 智能客服对话（公开接口，无需登录）
     * <p>
     * 接收用户问题，调用 ChatService 执行 RAG 流程，返回 AI 生成的回答
     * 以及引用的知识库来源。如果前端未提供 sessionId，则自动生成 UUID。
     *
     * @param request 包含问题、会话ID、可选的知识库ID
     * @return 包含 AI 回答文本和引用来源的响应
     */
    @PostMapping("/public/ai/chat")
    public Result<ChatResponseVO> chat(@RequestBody ChatRequestDTO request, HttpServletRequest httpRequest) {
        // 匿名限流：本接口无需登录，但后端会真实调用付费 LLM API。
        // 若不限制，匿名脚本可无上限消耗 API 额度，而登录限流对此完全不起作用。
        String clientIp = resolveClientIp(httpRequest);
        if (rateLimiter.tryAcquire(ANON_CHAT_KEY_PREFIX + clientIp, ANON_CHAT_LIMIT, ANON_CHAT_WINDOW) < 0) {
            throw new RateLimitExceededException("请求过于频繁，请稍后再试");
        }

        // 如果没有会话ID，自动生成一个 UUID 作为新会话标识
        if (request.getSessionId() == null || request.getSessionId().isBlank()) {
            request.setSessionId(UUID.randomUUID().toString());
        }
        return Result.ok(chatService.chat(currentUserIdOrAnonymous(), request));
    }

    /**
     * 解析客户端真实 IP —— 作为匿名限流的维度
     * <p>
     * <b>前提与风险</b>：优先取 {@code X-Forwarded-For} 的第一段，这要求应用部署在
     * <b>可信反向代理之后</b>，并由代理负责剥离客户端自带的同名请求头。
     * 若应用直接对外暴露且网关未做处理，攻击者可伪造该头来绕过限流；
     * 直连场景下该头通常不存在，方法会自动回退到 {@code getRemoteAddr()}。
     *
     * @param request HTTP 请求
     * @return 客户端 IP
     */
    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            // XFF 形如 "client, proxy1, proxy2"，只有第一段是原始客户端
            String first = forwarded.split(",")[0].trim();
            if (StringUtils.hasText(first)) {
                return first;
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * 创建知识库（管理员接口）
     *
     * @param dto 知识库名称、描述、工作空间ID
     * @return 创建成功的知识库实体
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/knowledge-base")
    public Result<KnowledgeBase> createKnowledgeBase(@RequestBody KnowledgeBaseDTO dto) {
        return Result.ok(knowledgeService.create(dto));
    }

    /**
     * 查询知识库列表（管理员接口）
     *
     * @param workspaceId 工作空间ID，0 表示查询平台级知识库
     * @return 知识库列表（按创建时间倒序）
     */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/knowledge-base/list")
    public Result<List<KnowledgeBase>> listKnowledgeBase(
            @RequestParam(required = false, defaultValue = "0") Long workspaceId) {
        return Result.ok(knowledgeService.listByWorkspace(workspaceId));
    }

    /**
     * 删除知识库（管理员接口）
     * <p>
     * 同时删除知识库关联的所有文档记录和向量数据。
     *
     * @param kbId 知识库ID
     * @return 操作结果
     */
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/admin/knowledge-base/{kbId}")
    public Result<Void> deleteKnowledgeBase(@PathVariable Long kbId) {
        knowledgeService.delete(kbId);
        return Result.ok("知识库已删除", null);
    }

    /**
     * 上传文档到知识库（管理员接口）
     * <p>
     * 支持 PDF/Word/TXT 等格式，上传后自动完成解析、分段、向量化、存储。
     *
     * @param kbId 目标知识库ID
     * @param file 上传的文件（MultipartFile）
     * @return 文档实体（包含处理状态）
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/knowledge-base/{kbId}/document")
    public Result<KnowledgeDocument> uploadDocument(@PathVariable Long kbId,
                                                     @RequestParam("file") MultipartFile file) {
        return Result.ok(knowledgeService.uploadDocument(kbId, file));
    }

    /**
     * 查询知识库下的文档列表（管理员接口）
     *
     * @param kbId 知识库ID
     * @return 文档列表（按创建时间倒序）
     */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/knowledge-base/{kbId}/document")
    public Result<List<KnowledgeDocument>> listDocuments(@PathVariable Long kbId) {
        return Result.ok(knowledgeService.listDocuments(kbId));
    }

    /**
     * 删除文档（管理员接口）
     * <p>
     * 同时删除向量库中该文档的所有向量数据。
     *
     * @param docId 文档ID
     * @return 操作结果
     */
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/admin/knowledge-base/document/{docId}")
    public Result<Void> deleteDocument(@PathVariable Long docId) {
        knowledgeService.deleteDocument(docId);
        return Result.ok("文档已删除", null);
    }
}
