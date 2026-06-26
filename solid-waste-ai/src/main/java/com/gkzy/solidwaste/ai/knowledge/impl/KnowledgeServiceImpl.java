package com.gkzy.solidwaste.ai.knowledge.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gkzy.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.gkzy.solidwaste.ai.entity.KnowledgeBase;
import com.gkzy.solidwaste.ai.entity.KnowledgeDocument;
import com.gkzy.solidwaste.ai.knowledge.*;
import com.gkzy.solidwaste.ai.mapper.KnowledgeBaseMapper;
import com.gkzy.solidwaste.ai.mapper.KnowledgeDocumentMapper;
import com.gkzy.solidwaste.common.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * 知识库管理服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeServiceImpl implements KnowledgeService {

    private final KnowledgeBaseMapper kbMapper;
    private final KnowledgeDocumentMapper docMapper;
    private final DocumentParser documentParser;
    private final EmbeddingService embeddingService;
    private final VectorStoreService vectorStoreService;

    @Override
    public KnowledgeBase create(KnowledgeBaseDTO dto) {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setName(dto.getName());
        kb.setDescription(dto.getDescription());
        kb.setWorkspaceId(dto.getWorkspaceId() != null ? dto.getWorkspaceId() : 0L);
        kb.setStatus(1);
        kbMapper.insert(kb);
        log.info("知识库创建成功: id={}, name={}", kb.getId(), kb.getName());
        return kb;
    }

    @Override
    public List<KnowledgeBase> listByWorkspace(Long workspaceId) {
        return kbMapper.selectList(
                new LambdaQueryWrapper<KnowledgeBase>()
                        .eq(KnowledgeBase::getWorkspaceId, workspaceId)
                        .eq(KnowledgeBase::getStatus, 1)
                        .orderByDesc(KnowledgeBase::getCreateTime));
    }

    @Override
    @Transactional
    public void delete(Long kbId) {
        // 删除知识库下所有文档
        docMapper.delete(new LambdaQueryWrapper<KnowledgeDocument>().eq(KnowledgeDocument::getKbId, kbId));
        // 删除知识库
        kbMapper.deleteById(kbId);
        // 删除向量数据
        vectorStoreService.deleteByKbId(kbId);
        log.info("知识库删除成功: id={}", kbId);
    }

    @Override
    @Transactional
    public KnowledgeDocument uploadDocument(Long kbId, MultipartFile file) {
        // 1. 验证知识库存在
        KnowledgeBase kb = kbMapper.selectById(kbId);
        if (kb == null) throw new BusinessException("知识库不存在");

        // 2. 创建文档记录（状态：处理中）
        KnowledgeDocument doc = new KnowledgeDocument();
        doc.setKbId(kbId);
        doc.setFilename(file.getOriginalFilename());
        doc.setStatus(0); // 处理中
        docMapper.insert(doc);

        // 3. 解析文档
        try {
            String text = documentParser.parse(file);
            doc.setContent(text);

            // 4. 分段
            List<String> chunks = documentParser.chunk(text);
            doc.setChunkCount(chunks.size());

            // 5. 逐段向量化并存储
            for (int i = 0; i < chunks.size(); i++) {
                float[] vector = embeddingService.embed(chunks.get(i));
                vectorStoreService.storeVector(kbId, doc.getId(), file.getOriginalFilename(), i, chunks.get(i), vector);
            }

            // 6. 更新状态为完成
            doc.setStatus(1);
            docMapper.updateById(doc);
            log.info("文档处理完成: kbId={}, docId={}, chunks={}", kbId, doc.getId(), chunks.size());
        } catch (IOException e) {
            doc.setStatus(2); // 失败
            docMapper.updateById(doc);
            throw new BusinessException("文档处理失败: " + e.getMessage());
        }
        return doc;
    }

    @Override
    public List<KnowledgeDocument> listDocuments(Long kbId) {
        return docMapper.selectList(
                new LambdaQueryWrapper<KnowledgeDocument>()
                        .eq(KnowledgeDocument::getKbId, kbId)
                        .orderByDesc(KnowledgeDocument::getCreateTime));
    }

    @Override
    public void deleteDocument(Long docId) {
        docMapper.deleteById(docId);
        // 注意：向量数据通过 kb:kbId:doc:docId:chunk:* 模式可在后续清理
        log.info("文档删除: docId={}", docId);
    }
}
