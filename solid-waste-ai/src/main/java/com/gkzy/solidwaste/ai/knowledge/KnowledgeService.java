package com.gkzy.solidwaste.ai.knowledge;

import com.gkzy.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.gkzy.solidwaste.ai.entity.KnowledgeBase;
import com.gkzy.solidwaste.ai.entity.KnowledgeDocument;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 知识库管理服务 —— 知识库 CRUD + 文档上传/处理
 */
public interface KnowledgeService {

    /** 创建知识库 */
    KnowledgeBase create(KnowledgeBaseDTO dto);

    /** 知识库列表（按工作空间） */
    List<KnowledgeBase> listByWorkspace(Long workspaceId);

    /** 删除知识库（同时删除关联向量） */
    void delete(Long kbId);

    /** 上传文档并处理（解析→分段→向量化→存储） */
    KnowledgeDocument uploadDocument(Long kbId, MultipartFile file);

    /** 知识库下的文档列表 */
    List<KnowledgeDocument> listDocuments(Long kbId);

    /** 删除文档 */
    void deleteDocument(Long docId);
}
