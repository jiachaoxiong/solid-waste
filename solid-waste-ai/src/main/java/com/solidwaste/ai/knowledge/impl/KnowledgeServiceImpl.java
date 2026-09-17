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
 * <p>
 * 提供知识库的完整生命周期管理，以及文档上传处理的全流程自动化：
 * <ol>
 *   <li><b>文档解析</b>：使用 Apache Tika 解析 PDF/Word/TXT/HTML 等多种格式</li>
 *   <li><b>智能分段</b>：使用 TokenTextSplitter 按语义边界切分文本（chunkSize=500, overlap=100）</li>
 *   <li><b>向量化</b>：通过通义千问 Embedding 模型将文本转为向量</li>
 *   <li><b>持久存储</b>：存入 Redis VectorStore，支持元数据过滤检索</li>
 * </ol>
 * <p>
 * 使用 @Service 注册为 Spring Bean，@Transactional 确保知识库和文档的删除操作事务一致性。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeServiceImpl implements KnowledgeService {

    /** 知识库 MyBatis-Plus Mapper */
    private final KnowledgeBaseMapper kbMapper;
    /** 知识文档 MyBatis-Plus Mapper */
    private final KnowledgeDocumentMapper docMapper;
    /** RedisVectorStore——Spring AI 向量存储，内部自动完成 embedding + 存储 */
    private final VectorStore vectorStore;
    /** TokenTextSplitter——文档分段处理器（chunkSize=500, overlap=100） */
    private final DocumentTransformer textSplitter;

    /**
     * 创建知识库
     * <p>
     * 根据 DTO 创建知识库记录，默认状态为启用(1)，默认工作空间为平台级(0)。
     *
     * @param dto 知识库名称、描述、所属工作空间
     * @return 创建成功的知识库实体（包含自动生成的主键ID）
     */
    @Override
    public KnowledgeBase create(KnowledgeBaseDTO dto) {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setName(dto.getName());
        kb.setDescription(dto.getDescription());
        // workspaceId 为 null 时默认为0（平台级知识库）
        kb.setWorkspaceId(dto.getWorkspaceId() != null ? dto.getWorkspaceId() : 0L);
        kb.setStatus(1);  // 状态：正常
        kbMapper.insert(kb);
        log.info("知识库创建成功: id={}, name={}", kb.getId(), kb.getName());
        return kb;
    }

    /**
     * 按工作空间查询知识库列表
     * <p>
     * 仅返回状态正常(status=1)的知识库，按创建时间倒序排列。
     *
     * @param workspaceId 工作空间ID，0 为平台级
     * @return 知识库列表
     */
    @Override
    public List<KnowledgeBase> listByWorkspace(Long workspaceId) {
        return kbMapper.selectList(
                new LambdaQueryWrapper<KnowledgeBase>()
                        .eq(KnowledgeBase::getWorkspaceId, workspaceId)
                        .eq(KnowledgeBase::getStatus, 1)  // 仅查询启用的知识库
                        .orderByDesc(KnowledgeBase::getCreateTime));
    }

    /**
     * 删除知识库（事务操作）
     * <p>
     * 三步级联删除：先删向量数据，再删文档记录，最后删知识库本身。
     * 使用 @Transactional 确保三步操作在同一个事务中完成。
     *
     * @param kbId 知识库ID
     */
    @Override
    @Transactional
    public void delete(Long kbId) {
        // 步骤1：删除 Redis 向量库中该知识库的所有向量数据
        vectorStore.delete("kb_id == " + kbId);
        // 步骤2：删除 MySQL 中该知识库下的所有文档记录
        docMapper.delete(new LambdaQueryWrapper<KnowledgeDocument>().eq(KnowledgeDocument::getKbId, kbId));
        // 步骤3：删除知识库记录本身
        kbMapper.deleteById(kbId);
        log.info("知识库删除成功: id={}", kbId);
    }

    /**
     * 上传文档并自动处理（事务操作）
     * <p>
     * 完整处理流程：
     * <ol>
     *   <li>验证知识库是否存在</li>
     *   <li>创建文档记录（状态：处理中）</li>
     *   <li>使用 Tika 解析文档全文</li>
     *   <li>使用 TokenTextSplitter 分段</li>
     *   <li>为每个分段添加元数据（kb_id/doc_id/filename）</li>
     *   <li>向量化并存储到 Redis VectorStore</li>
     *   <li>更新文档状态为已完成</li>
     * </ol>
     * <p>
     * 如果处理过程中出现 IO 异常，会将文档状态标记为失败(2)，并抛出业务异常。
     *
     * @param kbId 目标知识库ID
     * @param file 上传的文件（支持 PDF/Word/TXT/HTML 等格式）
     * @return 处理完成的文档实体
     * @throws BusinessException 当知识库不存在或文档处理失败时抛出
     */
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
        doc.setStatus(0);  // 处理中
        docMapper.insert(doc);

        try {
            // 3. Tika 解析文档——支持 PDF/Word/TXT/HTML 等常见格式
            TikaDocumentReader reader = new TikaDocumentReader(
                    new InputStreamResource(file.getInputStream()));
            List<Document> documents = reader.get();

            // 4. 智能分段——按语义边界切分为多段（chunkSize=500 tokens, overlap=100 tokens）
            List<Document> chunks = textSplitter.apply(documents);

            // 5. 为每个分段添加元数据——这些元数据将存入向量库，用于后续过滤检索
            for (Document chunk : chunks) {
                chunk.getMetadata().put("kb_id", kbId);
                chunk.getMetadata().put("doc_id", doc.getId());
                chunk.getMetadata().put("filename", file.getOriginalFilename());
            }

            // 6. 向量化 + 存储——VectorStore 内部调用 EmbeddingModel 进行向量化，
            //    然后存入 Redis Stack 的向量索引中
            vectorStore.add(chunks);

            // 7. 更新文档状态为已完成
            doc.setContent(documents.stream().map(Document::getText)
                    .collect(Collectors.joining("\n")));
            doc.setChunkCount(chunks.size());
            doc.setStatus(1);  // 已完成
            docMapper.updateById(doc);
            log.info("文档处理完成: kbId={}, docId={}, chunks={}", kbId, doc.getId(), chunks.size());
        } catch (IOException e) {
            // 处理失败：更新状态为失败(2)，抛出业务异常通知前端
            doc.setStatus(2);
            docMapper.updateById(doc);
            throw new BusinessException("文档处理失败: " + e.getMessage());
        }
        return doc;
    }

    /**
     * 查询知识库下的文档列表
     * <p>
     * 返回指定知识库下的所有文档，按创建时间倒序排列。
     *
     * @param kbId 知识库ID
     * @return 文档列表（包含处理中和已完成的文档）
     */
    @Override
    public List<KnowledgeDocument> listDocuments(Long kbId) {
        return docMapper.selectList(
                new LambdaQueryWrapper<KnowledgeDocument>()
                        .eq(KnowledgeDocument::getKbId, kbId)
                        .orderByDesc(KnowledgeDocument::getCreateTime));
    }

    /**
     * 删除文档
     * <p>
     * 先删除 Redis 向量库中该文档的所有向量数据（按 doc_id + kb_id 精确过滤），
     * 再删除 MySQL 中的文档记录。
     *
     * @param docId 文档ID
     */
    @Override
    public void deleteDocument(Long docId) {
        KnowledgeDocument doc = docMapper.selectById(docId);
        if (doc != null) {
            // 从向量库中删除该文档的所有向量（使用 doc_id 和 kb_id 双重过滤确保精确匹配）
            vectorStore.delete("doc_id == " + docId + " && kb_id == " + doc.getKbId());
        }
        docMapper.deleteById(docId);
        log.info("文档删除: docId={}", docId);
    }
}
