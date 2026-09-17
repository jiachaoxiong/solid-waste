package com.solidwaste.ai.knowledge.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.ai.dto.KnowledgeBaseDTO;
import com.solidwaste.ai.entity.KnowledgeBase;
import com.solidwaste.ai.entity.KnowledgeDocument;
import com.solidwaste.ai.mapper.KnowledgeBaseMapper;
import com.solidwaste.ai.mapper.KnowledgeDocumentMapper;
import com.solidwaste.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.document.DocumentTransformer;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * KnowledgeServiceImpl 单元测试
 * <p>
 * 测试知识库管理的核心功能：
 * <ul>
 *   <li>知识库的创建、查询、删除</li>
 *   <li>文档上传处理流程（解析→分段→向量化→存储）</li>
 *   <li>文档查询与删除</li>
 *   <li>异常场景（知识库不存在、文档处理失败等）</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("KnowledgeServiceImpl 单元测试")
class KnowledgeServiceImplTest {

    /** 知识库 Mapper */
    @Mock
    private KnowledgeBaseMapper kbMapper;

    /** 知识文档 Mapper */
    @Mock
    private KnowledgeDocumentMapper docMapper;

    /** Redis 向量存储 */
    @Mock
    private VectorStore vectorStore;

    /** 文档分段处理器 */
    @Mock
    private DocumentTransformer textSplitter;

    /** 被测试的知识库服务实现 */
    @InjectMocks
    private KnowledgeServiceImpl knowledgeService;

    /** 测试用的知识库实体模版 */
    private KnowledgeBase testKb;

    @BeforeEach
    void setUp() {
        testKb = new KnowledgeBase();
        testKb.setId(1L);
        testKb.setName("固废法规库");
        testKb.setDescription("固废相关法律法规");
        testKb.setWorkspaceId(0L);
        testKb.setStatus(1);
    }

    @Nested
    @DisplayName("知识库 CRUD 操作")
    class KnowledgeBaseCrud {

        /**
         * 测试：创建知识库成功
         * 验证知识库名称、描述、工作空间等信息正确保存
         */
        @Test
        @DisplayName("创建知识库 - 正常创建并返回知识库实体")
        void shouldCreateKnowledgeBase() {
            // 准备 DTO
            KnowledgeBaseDTO dto = new KnowledgeBaseDTO();
            dto.setName("固废法规库");
            dto.setDescription("固废相关法律法规");
            dto.setWorkspaceId(0L);

            // 执行创建
            KnowledgeBase result = knowledgeService.create(dto);

            // 验证 insert 被调用
            ArgumentCaptor<KnowledgeBase> captor = ArgumentCaptor.forClass(KnowledgeBase.class);
            verify(kbMapper, times(1)).insert(captor.capture());
            KnowledgeBase inserted = captor.getValue();
            assertThat(inserted.getName()).isEqualTo("固废法规库");
            assertThat(inserted.getDescription()).isEqualTo("固废相关法律法规");
            assertThat(inserted.getWorkspaceId()).isEqualTo(0L);
            assertThat(inserted.getStatus()).isEqualTo(1);
        }

        /**
         * 测试：workspaceId 为 null 时默认为 0
         */
        @Test
        @DisplayName("创建知识库 - workspaceId 为 null 时默认为 0")
        void shouldDefaultWorkspaceIdToZero() {
            KnowledgeBaseDTO dto = new KnowledgeBaseDTO();
            dto.setName("平台知识库");
            dto.setWorkspaceId(null);  // 不指定工作空间

            knowledgeService.create(dto);

            ArgumentCaptor<KnowledgeBase> captor = ArgumentCaptor.forClass(KnowledgeBase.class);
            verify(kbMapper).insert(captor.capture());
            assertThat(captor.getValue().getWorkspaceId()).isEqualTo(0L);
        }

        /**
         * 测试：按工作空间查询知识库列表
         */
        @Test
        @DisplayName("查询知识库列表 - 按工作空间筛选启用的知识库")
        void shouldListByWorkspace() {
            // 准备 Mock 返回数据
            List<KnowledgeBase> mockList = List.of(testKb);
            when(kbMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(mockList);

            // 执行查询
            List<KnowledgeBase> result = knowledgeService.listByWorkspace(0L);

            // 验证返回值
            assertThat(result).hasSize(1);
            assertThat(result.get(0).getName()).isEqualTo("固废法规库");
            verify(kbMapper, times(1)).selectList(any(LambdaQueryWrapper.class));
        }

        /**
         * 测试：删除知识库（级联删除向量和文档）
         */
        @Test
        @DisplayName("删除知识库 - 级联删除向量数据、文档记录和知识库")
        void shouldDeleteKnowledgeBase() {
            // 执行删除
            knowledgeService.delete(1L);

            // 验证三步级联删除
            verify(vectorStore, times(1)).delete("kb_id == 1");
            verify(docMapper, times(1)).delete(any(LambdaQueryWrapper.class));
            verify(kbMapper, times(1)).deleteById(1L);
        }
    }

    @Nested
    @DisplayName("文档上传与处理")
    class DocumentUpload {

        /**
         * 测试：上传文档成功
         * 验证完整的文档处理流程：解析→分段→加元数据→向量化→更新状态
         */
        @Test
        @DisplayName("上传文档 - 完整处理流程成功")
        void shouldUploadDocumentSuccessfully() throws IOException {
            // 准备 Mock：知识库存在
            when(kbMapper.selectById(1L)).thenReturn(testKb);

            // 准备上传文件
            MultipartFile file = new MockMultipartFile(
                    "file",
                    "固废法规.pdf",
                    "application/pdf",
                    "这是固废法规的PDF文档内容。".getBytes()
            );

            // Mock 分段结果
            Document doc1 = new Document("段落1内容");
            Document doc2 = new Document("段落2内容");
            List<Document> chunks = Arrays.asList(doc1, doc2);
            when(textSplitter.apply(anyList())).thenReturn(chunks);

            // 执行上传
            KnowledgeDocument result = knowledgeService.uploadDocument(1L, file);

            // 验证文档记录已插入
            ArgumentCaptor<KnowledgeDocument> insertCaptor = ArgumentCaptor.forClass(KnowledgeDocument.class);
            verify(docMapper, times(1)).insert(insertCaptor.capture());
            KnowledgeDocument inserted = insertCaptor.getValue();
            assertThat(inserted.getKbId()).isEqualTo(1L);
            assertThat(inserted.getFilename()).isEqualTo("固废法规.pdf");
            // 注意：insert 后代码会继续处理并调用 doc.setStatus(1)，
            // 由于是同一个对象引用，captured 对象的状态最终为已完成(1)
            assertThat(inserted.getStatus()).isEqualTo(1);  // 完成后状态

            // 验证向量存储被调用
            verify(vectorStore, times(1)).add(chunks);

            // 验证文档状态更新为已完成
            ArgumentCaptor<KnowledgeDocument> updateCaptor = ArgumentCaptor.forClass(KnowledgeDocument.class);
            verify(docMapper, times(1)).updateById(updateCaptor.capture());
            KnowledgeDocument updated = updateCaptor.getValue();
            assertThat(updated.getStatus()).isEqualTo(1);  // 已完成
            assertThat(updated.getChunkCount()).isEqualTo(2);  // 2个分段
        }

        /**
         * 测试：上传文档到不存在的知识库
         * 验证抛出 BusinessException
         */
        @Test
        @DisplayName("上传文档 - 知识库不存在时抛出异常")
        void shouldThrowWhenKbNotFound() {
            // Mock 知识库不存在
            when(kbMapper.selectById(999L)).thenReturn(null);

            MultipartFile file = new MockMultipartFile(
                    "file", "test.txt", "text/plain", "content".getBytes()
            );

            // 验证抛出异常
            assertThatThrownBy(() -> knowledgeService.uploadDocument(999L, file))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("知识库不存在");

            // 验证没有进行后续处理
            verify(docMapper, never()).insert(any(KnowledgeDocument.class));
            verify(vectorStore, never()).add(anyList());
        }
    }

    @Nested
    @DisplayName("文档查询与删除")
    class DocumentQuery {

        /**
         * 测试：查询知识库下的文档列表
         */
        @Test
        @DisplayName("查询文档列表 - 按知识库ID查询")
        void shouldListDocuments() {
            KnowledgeDocument doc = new KnowledgeDocument();
            doc.setId(1L);
            doc.setKbId(1L);
            doc.setFilename("固废法规.pdf");
            doc.setStatus(1);

            when(docMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(doc));

            List<KnowledgeDocument> result = knowledgeService.listDocuments(1L);

            assertThat(result).hasSize(1);
            assertThat(result.get(0).getFilename()).isEqualTo("固废法规.pdf");
            verify(docMapper, times(1)).selectList(any(LambdaQueryWrapper.class));
        }

        /**
         * 测试：删除文档
         * 验证向量数据和文档记录都被删除
         */
        @Test
        @DisplayName("删除文档 - 同时删除向量数据和文档记录")
        void shouldDeleteDocument() {
            KnowledgeDocument doc = new KnowledgeDocument();
            doc.setId(1L);
            doc.setKbId(1L);

            when(docMapper.selectById(1L)).thenReturn(doc);

            knowledgeService.deleteDocument(1L);

            // 验证向量数据删除（按 doc_id + kb_id 过滤）
            verify(vectorStore, times(1)).delete("doc_id == 1 && kb_id == 1");
            // 验证文档记录删除
            verify(docMapper, times(1)).deleteById(1L);
        }

        /**
         * 测试：删除不存在的文档
         * 验证不会删除向量数据，仅删除文档记录
         */
        @Test
        @DisplayName("删除文档 - 文档不存在时不删除向量")
        void shouldOnlyDeleteRecordWhenDocNotFound() {
            when(docMapper.selectById(999L)).thenReturn(null);

            knowledgeService.deleteDocument(999L);

            // 未找到文档，不删除向量
            verify(vectorStore, never()).delete(anyString());
            // 仍执行文档记录删除
            verify(docMapper, times(1)).deleteById(999L);
        }
    }
}
