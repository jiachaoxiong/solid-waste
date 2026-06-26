package com.gkzy.solidwaste.ai.controller;

import com.gkzy.solidwaste.ai.chat.ChatService;
import com.gkzy.solidwaste.ai.dto.ChatRequestDTO;
import com.gkzy.solidwaste.ai.dto.ChatResponseVO;
import com.gkzy.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.gkzy.solidwaste.ai.entity.KnowledgeBase;
import com.gkzy.solidwaste.ai.entity.KnowledgeDocument;
import com.gkzy.solidwaste.ai.knowledge.KnowledgeService;
import com.gkzy.solidwaste.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * AI 功能 REST 控制器 —— 智能客服 + 知识库管理
 * 公开接口路径：/api/public/ai/chat（无需登录）
 * 管理接口路径：/api/admin/knowledge-base/**（需管理员权限）
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AiController {

    private final ChatService chatService;
    private final KnowledgeService knowledgeService;

    /**
     * AI 智能客服对话（公开接口，无需登录）
     * @param request 包含问题、会话ID、知识库ID
     * @param userId  可选用户ID，未登录时默认为0
     */
    @PostMapping("/public/ai/chat")
    public Result<ChatResponseVO> chat(@RequestBody ChatRequestDTO request,
                                       @RequestParam(required = false, defaultValue = "0") Long userId) {
        // 如果没有会话ID，自动生成一个
        if (request.getSessionId() == null || request.getSessionId().isBlank()) {
            request.setSessionId(java.util.UUID.randomUUID().toString());
        }
        return Result.ok(chatService.chat(userId, request));
    }

    /** 创建知识库 */
    @PostMapping("/admin/knowledge-base")
    public Result<KnowledgeBase> createKnowledgeBase(@RequestBody KnowledgeBaseDTO dto) {
        return Result.ok(knowledgeService.create(dto));
    }

    /** 知识库列表 */
    @GetMapping("/admin/knowledge-base/list")
    public Result<List<KnowledgeBase>> listKnowledgeBase(
            @RequestParam(required = false, defaultValue = "0") Long workspaceId) {
        return Result.ok(knowledgeService.listByWorkspace(workspaceId));
    }

    /** 删除知识库 */
    @DeleteMapping("/admin/knowledge-base/{kbId}")
    public Result<Void> deleteKnowledgeBase(@PathVariable Long kbId) {
        knowledgeService.delete(kbId);
        return Result.ok("知识库已删除", null);
    }

    /** 上传文档到知识库 */
    @PostMapping("/admin/knowledge-base/{kbId}/document")
    public Result<KnowledgeDocument> uploadDocument(@PathVariable Long kbId,
                                                     @RequestParam("file") MultipartFile file) {
        return Result.ok(knowledgeService.uploadDocument(kbId, file));
    }

    /** 知识库文档列表 */
    @GetMapping("/admin/knowledge-base/{kbId}/document")
    public Result<List<KnowledgeDocument>> listDocuments(@PathVariable Long kbId) {
        return Result.ok(knowledgeService.listDocuments(kbId));
    }

    /** 删除文档 */
    @DeleteMapping("/admin/knowledge-base/document/{docId}")
    public Result<Void> deleteDocument(@PathVariable Long docId) {
        knowledgeService.deleteDocument(docId);
        return Result.ok("文档已删除", null);
    }
}
