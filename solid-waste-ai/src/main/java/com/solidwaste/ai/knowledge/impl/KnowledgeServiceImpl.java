package com.solidwaste.ai.knowledge.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.solidwaste.ai.entity.KnowledgeBase;
import com.solidwaste.ai.entity.KnowledgeDocument;
import com.solidwaste.ai.knowledge.KnowledgeService;
import com.solidwaste.ai.mapper.KnowledgeBaseMapper;
import com.solidwaste.ai.mapper.KnowledgeDocumentMapper;
import com.solidwaste.common.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.document.DocumentTransformer;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 知识库管理服务实现 —— 基于 Spring AI VectorStore + TikaDocumentReader
 * 自动完成：文档解析 → 分段 → 向量化 → 存储
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeServiceImpl implements KnowledgeService {

    private final KnowledgeBaseMapper kbMapper;
    private final KnowledgeDocumentMapper docMapper;
    private final VectorStore vectorStore;           // RedisVectorStore（自动 embedding + 存储）
    private final DocumentTransformer textSplitter;  // TokenTextSplitter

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
        // 删除向量数据（按 kb_id 过滤）
        vectorStore.delete("kb_id == " + kbId);
        // 删除文档记录
        docMapper.delete(new LambdaQueryWrapper<KnowledgeDocument>().eq(KnowledgeDocument::getKbId, kbId));
        // 删除知识库
        kbMapper.deleteById(kbId);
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
        doc.setStatus(0);
        docMapper.insert(doc);

        try {
            // 3. Tika 解析文档（支持 PDF/Word/TXT 等）
            TikaDocumentReader reader = new TikaDocumentReader(
                    new InputStreamResource(file.getInputStream()));
            List<Document> documents = reader.read();

            // 4. 分段
            List<Document> chunks = textSplitter.apply(documents);

            // 5. 为每个 chunk 添加元数据（用于后续过滤检索）
            for (Document chunk : chunks) {
                chunk.getMetadata().put("kb_id", kbId);
                chunk.getMetadata().put("doc_id", doc.getId());
                chunk.getMetadata().put("filename", file.getOriginalFilename());
            }

            // 6. 自动 embedding + 存储到 Redis Stack（VectorStore 内部处理）
            vectorStore.add(chunks);

            // 7. 更新文档状态为完成
            doc.setContent(documents.stream().map(Document::getText)
                    .collect(Collectors.joining("\n")));
            doc.setChunkCount(chunks.size());
            doc.setStatus(1);
            docMapper.updateById(doc);
            log.info("文档处理完成: kbId={}, docId={}, chunks={}", kbId, doc.getId(), chunks.size());
        } catch (IOException e) {
            doc.setStatus(2);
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
        KnowledgeDocument doc = docMapper.selectById(docId);
        if (doc != null) {
            vectorStore.delete("doc_id == " + docId + " && kb_id == " + doc.getKbId());
        }
        docMapper.deleteById(docId);
        log.info("文档删除: docId={}", docId);
    }
}
