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
import org.springframework.ai.vectorstore.SearchRequest;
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

        // 模拟 MyBatis-Plus 插入后回填自增主键（真实环境必然发生）。
        // 几乎所有写入路径都依赖 doc.getId()：向量元数据的 doc_id、回读验证的过滤条件、
        // 重建时的删除条件都由它拼出；缺了它过滤表达式会变成 "doc_id == null" 并抛解析异常。
        // 用 lenient() 是因为部分用例（如校验失败路径）根本不会走到 insert。
        lenient().doAnswer(invocation -> {
            ((KnowledgeDocument) invocation.getArgument(0)).setId(99L);
            return 1;
        }).when(docMapper).insert(any(KnowledgeDocument.class));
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
         * 验证完整的文档处理流程：解析→分段→加元数据→向量化→回读验证→更新状态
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

            // ★ 关键打桩：写入后的"回读验证"必须能查到向量，否则状态会变成 3（向量未生效）
            stubProbeHit();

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

            // 验证向量元数据三件套（kb_id/doc_id/filename）都已写入且 doc_id 是真实主键：
            // 它们必须与 AiConfig 中注册的元数据字段同名，否则过滤与引用来源都会失效
            assertThat(doc1.getMetadata()).containsEntry("kb_id", 1L)
                    .containsEntry("doc_id", 99L)
                    .containsEntry("filename", "固废法规.pdf");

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

    @Nested
    @DisplayName("上传前置校验（服务端）")
    class UploadValidation {

        /**
         * 测试：空文件被拒绝
         * <p>
         * 前端的 accept / 大小校验只是体验优化，可被绕过，因此服务端必须自己拒。
         */
        @Test
        @DisplayName("空文件 - 直接拒绝且不产生文档记录")
        void shouldRejectEmptyFile() {
            when(kbMapper.selectById(1L)).thenReturn(testKb);
            MultipartFile empty = new MockMultipartFile("file", "空.pdf", "application/pdf", new byte[0]);

            assertThatThrownBy(() -> knowledgeService.uploadDocument(1L, empty))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("请选择要上传的文件");

            verify(docMapper, never()).insert(any(KnowledgeDocument.class));
            verify(vectorStore, never()).add(anyList());
        }

        /**
         * 测试：扩展名不在白名单内被拒绝
         * <p>
         * 修复前服务端完全不校验类型，Tika 能识别什么就收什么（等于"什么都收"）。
         */
        @Test
        @DisplayName("可执行文件 - 扩展名不在白名单时拒绝")
        void shouldRejectUnsupportedExtension() {
            when(kbMapper.selectById(1L)).thenReturn(testKb);
            MultipartFile exe = new MockMultipartFile(
                    "file", "payload.exe", "application/octet-stream", "MZ".getBytes());

            assertThatThrownBy(() -> knowledgeService.uploadDocument(1L, exe))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("仅支持");

            verify(docMapper, never()).insert(any(KnowledgeDocument.class));
        }

        /**
         * 测试：文件名中的目录部分被剥离
         * <p>
         * 文件名会作为 Redis 的 tag 元数据写入，保留路径会让它带上 {@code \} / {@code /}，
         * 将来一旦按文件名过滤就会拼出非法查询。
         */
        @Test
        @DisplayName("带路径的文件名 - 只保留文件名本身")
        void shouldStripPathFromFilename() {
            when(kbMapper.selectById(1L)).thenReturn(testKb);
            MultipartFile file = new MockMultipartFile(
                    "file", "C:\\Users\\someone\\固废法.txt", "text/plain", "内容".getBytes());
            when(textSplitter.apply(anyList())).thenReturn(List.of(new Document("段落")));
            stubProbeHit();

            knowledgeService.uploadDocument(1L, file);

            ArgumentCaptor<KnowledgeDocument> captor = ArgumentCaptor.forClass(KnowledgeDocument.class);
            verify(docMapper).insert(captor.capture());
            assertThat(captor.getValue().getFilename()).isEqualTo("固废法.txt");
        }
    }

    @Nested
    @DisplayName("向量回读验证")
    class VectorVerification {

        /**
         * 测试：向量写进去了但索引查不到 → 状态必须记为 3，而不是"已完成"
         * <p>
         * <b>这是本次修复的核心断言</b>：实测事故中 MySQL 显示 9 篇文档"已完成、13 个分块"，
         * 而向量库里只剩 1 条 —— 界面与事实背离且没有任何提示。
         * 反事实：若去掉回读验证（只凭 add() 不抛异常就记成功），本用例会失败。
         */
        @Test
        @DisplayName("回读查不到 - 状态记为 3（向量未生效）并抛出业务异常")
        void shouldMarkVectorMissingWhenProbeReturnsEmpty() {
            when(kbMapper.selectById(1L)).thenReturn(testKb);
            MultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "内容".getBytes());
            when(textSplitter.apply(anyList())).thenReturn(List.of(new Document("段落")));
            // 模拟"写入返回成功、但按 doc_id 检索为空"（索引未生效的真实形态）
            when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

            assertThatThrownBy(() -> knowledgeService.uploadDocument(1L, file))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("向量检索不到");

            // 关键：失败状态必须落库（修复前带事务会把这条更新一起回滚，界面上什么都看不到）
            ArgumentCaptor<KnowledgeDocument> captor = ArgumentCaptor.forClass(KnowledgeDocument.class);
            verify(docMapper, times(1)).updateById(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(3);
        }

        /**
         * 测试：分段/向量化阶段抛出的其他运行时异常同样要落库为 3
         * <p>
         * 否则记录会永久停在"处理中(0)"，管理员既看不出失败也拿不到线索。
         */
        @Test
        @DisplayName("向量化链路异常 - 状态同样记为 3 而不是停在处理中")
        void shouldMarkVectorMissingOnRuntimeFailure() {
            when(kbMapper.selectById(1L)).thenReturn(testKb);
            MultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "内容".getBytes());
            // 分段器抛异常（可代表 Embedding 接口失败、Redis 不可达等同类问题）
            when(textSplitter.apply(anyList())).thenThrow(new IllegalStateException("Redis 不可达"));

            assertThatThrownBy(() -> knowledgeService.uploadDocument(1L, file))
                    .isInstanceOf(IllegalStateException.class);

            ArgumentCaptor<KnowledgeDocument> captor = ArgumentCaptor.forClass(KnowledgeDocument.class);
            verify(docMapper, times(1)).updateById(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("向量重建 rebuildVectors()")
    class RebuildVectors {

        /**
         * 测试：重建只处理留存了全文的文档，并在写入前清掉旧向量（幂等）
         */
        @Test
        @DisplayName("重建 - 逐篇重放写入并返回成功篇数")
        void shouldRebuildAllDocuments() {
            when(kbMapper.selectById(1L)).thenReturn(testKb);
            KnowledgeDocument withContent = docWith(11L, "固废法全文");
            KnowledgeDocument withoutContent = docWith(12L, null);
            when(docMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(withContent, withoutContent));
            when(textSplitter.apply(anyList())).thenReturn(List.of(new Document("段落")));
            stubProbeHit();

            int rebuilt = knowledgeService.rebuildVectors(1L);

            // 只有留了全文的那篇能重建；没有全文的必须跳过而不是记成失败
            assertThat(rebuilt).isEqualTo(1);
            // 幂等前提：重建前按 doc_id + kb_id 清掉旧向量，避免重复召回
            verify(vectorStore, times(1)).delete("doc_id == 11 && kb_id == 1");
            verify(vectorStore, times(1)).add(anyList());
            assertThat(withContent.getStatus()).isEqualTo(1);
            assertThat(withoutContent.getStatus()).isNull();  // 无全文的文档状态不动
            verify(docMapper, times(1)).updateById(any(KnowledgeDocument.class));
        }

        /**
         * 测试：单篇失败不中断整体，失败篇记为 3、成功篇记为 1
         */
        @Test
        @DisplayName("重建 - 单篇失败不影响其他文档")
        void shouldContinueWhenOneDocumentFails() {
            when(kbMapper.selectById(1L)).thenReturn(testKb);
            KnowledgeDocument bad = docWith(11L, "坏文档");
            KnowledgeDocument good = docWith(12L, "好文档");
            when(docMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(bad, good));
            when(textSplitter.apply(anyList())).thenReturn(List.of(new Document("段落")));
            // 第一次回读为空（失败），第二次命中（成功）
            when(vectorStore.similaritySearch(any(SearchRequest.class)))
                    .thenReturn(List.of())
                    .thenReturn(List.of(new Document("命中")));

            int rebuilt = knowledgeService.rebuildVectors(1L);

            assertThat(rebuilt).isEqualTo(1);
            assertThat(bad.getStatus()).isEqualTo(3);
            assertThat(good.getStatus()).isEqualTo(1);
        }

        /**
         * 测试：知识库不存在时直接抛异常，不触碰向量库
         */
        @Test
        @DisplayName("重建 - 知识库不存在时抛异常且无副作用")
        void shouldThrowWhenKbMissing() {
            when(kbMapper.selectById(999L)).thenReturn(null);

            assertThatThrownBy(() -> knowledgeService.rebuildVectors(999L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("知识库不存在");

            verify(vectorStore, never()).delete(anyString());
            verify(docMapper, never()).selectList(any(LambdaQueryWrapper.class));
        }
    }

    // ==================== 辅助方法 ====================

    /**
     * 打桩：向量回读验证能查到该文档的向量
     * <p>
     * 成功路径的必需前提 —— 不打桩时 Mockito 对 List 返回值默认给空列表，
     * 会被判定为"索引未生效"而记录状态 3。
     */
    private void stubProbeHit() {
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(new Document("命中片段")));
    }

    /**
     * 构造一条已有记录形态的文档（含主键与全文）
     *
     * @param id      文档ID
     * @param content 解析后的全文，null 表示未留存全文
     */
    private KnowledgeDocument docWith(Long id, String content) {
        KnowledgeDocument doc = new KnowledgeDocument();
        doc.setId(id);
        doc.setKbId(1L);
        doc.setFilename("doc-" + id + ".txt");
        doc.setContent(content);
        return doc;
    }
}
