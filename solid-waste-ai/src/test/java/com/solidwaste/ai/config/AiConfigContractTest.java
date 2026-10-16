package com.solidwaste.ai.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI 配置契约测试 —— 守住「配置与装配方式不许悄悄退化」这件事
 * <p>
 * <b>为什么需要它</b>：AI 板块有两类改动是<b>不会报错、只会静默出错</b>的：
 * <ol>
 *   <li><b>多厂商连接被合并</b>：DeepSeek（对话）与通义千问（向量化）共用 OpenAI 兼容协议，
 *       全靠 {@code spring.ai.openai.embedding.base-url/api-key} 这组 per-model 属性分开。
 *       谁删掉这两行，向量化请求就会打到 DeepSeek 上 —— 报错来源是 DeepSeek 而不是阿里云，
 *       排查时极易误判成「对话 key 有问题」；更糟的是若对方返回 200，
 *       就会用错误的语义空间写入向量，表现为「检索永远为空」。</li>
 *   <li><b>向量库被"简化"</b>：{@code kb_id} / {@code doc_id} / {@code filename} 三个元数据字段
 *       必须由手工 builder 注册，一旦有人改成"用自动配置"，过滤与引用来源会一起失效，
 *       而且不会有任何报错。</li>
 * </ol>
 * 这两件事都无法靠单元测试发现（它们只在真实调用时才显形），因此这里直接对
 * <b>配置文件与装配源码</b>做静态契约断言。与前端 {@code listFieldContract.test.js}
 * 的思路一致：从源码里读出事实，而不是各抄一份。
 * <p>
 * <b>说明</b>：本测试刻意用"剥离注释后的源码文本"做断言 ——
 * {@code AiConfig} 的注释里大量提到 {@code OpenAiApi}（讲解那个历史坑），
 * 不剥注释就会把"注释里提到"误判成"代码里用了"。
 */
@DisplayName("AI 配置契约（application.yml ↔ AiConfig）")
class AiConfigContractTest {

    /** 仓库根目录：Maven 以模块目录为工作目录运行测试，故上一级即仓库根 */
    private static final Path REPO_ROOT = Paths.get("..").toAbsolutePath().normalize();

    private static final Path APP_YML =
            REPO_ROOT.resolve("solid-waste-server/src/main/resources/application.yml");

    private static final Path AI_CONFIG =
            Paths.get("src/main/java/com/solidwaste/ai/config/AiConfig.java");

    /** 读文件并统一换行，避免 \r\n 影响按行匹配 */
    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException("读取失败（工作目录假设：模块目录）: " + path, e);
        }
    }

    /** 剥离 // 行注释与块注释，只留真正的代码 */
    private static String stripComments(String src) {
        return src.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)^\\s*//.*$", "");
    }

    // ==================== 多厂商连接必须分开 ====================

    @Test
    @DisplayName("向量化必须使用 embedding 专属的 base-url/api-key，不能与对话共用")
    void embeddingMustUseItsOwnConnection() {
        String yml = read(APP_YML);

        // 对话走 DeepSeek
        assertThat(yml).contains("base-url: https://api.deepseek.com");
        // 向量化走阿里云百炼（1.1.6 的 per-model 覆盖：OpenAIAutoConfigurationUtil 会优先取它）
        assertThat(yml).contains("base-url: https://dashscope.aliyuncs.com/compatible-mode");
        assertThat(yml).contains("api-key: ${QWEN_API_KEY");

        // 嵌入模型名与 metadata-mode 必须显式给出：
        // 漏了 model 会退回框架默认 text-embedding-ada-002（维度与语义空间都变）
        assertThat(yml).contains("model: text-embedding-v3");
        assertThat(yml).contains("metadata-mode: embed");
    }

    @Test
    @DisplayName("模型选择器必须显式声明，不依赖框架的 matchIfMissing 默认值")
    void modelSelectorsMustBeExplicit() {
        String yml = read(APP_YML);

        // 用正则而不是简单 contains：yml 里还有 openai.chat / openai.embedding 两个同名子块，
        // 只有"冒号后紧跟 openai"的那两行才是模型选择器（spring.ai.model.*）
        assertThat(yml).containsPattern("(?m)^\\s*model:\\s*$");
        assertThat(yml).containsPattern("(?m)^\\s*chat:\\s*openai\\s*$");
        assertThat(yml).containsPattern("(?m)^\\s*embedding:\\s*openai\\s*$");
    }

    @Test
    @DisplayName("不得再出现 1.0.x 时代的死配置与项目自造前缀")
    void mustNotKeepLegacyDeadConfig() {
        // 先剥掉整行注释再断言：下面的断言里有一条 doesNotContain("enabled: false")，
        // 而 application.yml 的注释里就写着"enabled: false → 关掉本功能"这样的用法示例 ——
        // 不剥注释会把【配置说明】判成【残留的死配置】，属于测试自己制造的假失败。
        String yml = stripYamlComments(read(APP_YML));

        // spring.ai.openai.embedding.enabled 只存在于 spring-ai 1.0.0-M6 的元数据里，
        // 1.1.6 无此属性（真正生效的开关是 spring.ai.model.embedding）
        assertThat(yml).doesNotContain("enabled: false");
        // 旧的项目自造前缀：Embedding 配置已迁到 spring.ai.openai.embedding.*
        assertThat(yml).doesNotContain("spring.ai.embedding.qwen");
        assertThat(yml).doesNotContain("qwen:");
        // 项目自造的 index 键（框架里没有这个属性）已改名为 index-name
        assertThat(yml).doesNotContain("index: solid-waste-rag");
        assertThat(yml).contains("index-name: solid-waste-rag");
    }

    // ==================== 装配方式不许退化 ====================

    @Test
    @DisplayName("AiConfig 不得再声明 EmbeddingModel / OpenAiApi 类型的 Bean")
    void mustNotDeclareEmbeddingOrApiBeans() {
        String code = stripComments(read(AI_CONFIG));

        // OpenAiApi 一旦成为容器 Bean，OpenAiChatAutoConfiguration#openAiApi() 会因
        // @ConditionalOnMissingBean 退让，而 openAiChatModel 是按类型注入的 ——
        // 对话会静默打到阿里云上。这是本项目历史上真实踩过的坑。
        assertThat(code).doesNotContain("OpenAiApi");
        assertThat(code).doesNotContain("OpenAiEmbeddingModel");
        assertThat(code).doesNotContain("public EmbeddingModel embeddingModel()");
        // 两个模型都由自动配置提供，本类不应再持有它们的配置字段
        assertThat(code).doesNotContain("qwenApiKey");
        assertThat(code).doesNotContain("qwenBaseUrl");
    }

    @Test
    @DisplayName("向量库必须仍是手工 Bean，且三个业务元数据字段一个都不能少")
    void vectorStoreMustStayManualWithMetadataFields() {
        String code = stripComments(read(AI_CONFIG));

        // 自动配置在本项目不可能生效（@ConditionalOnBean(JedisConnectionFactory) 匹配不上
        // Lettuce 的连接工厂），且它没有 metadata-fields 属性 —— 所以这段必须手工写。
        assertThat(code).contains("public VectorStore vectorStore(EmbeddingModel embeddingModel)");
        assertThat(code).contains("RedisVectorStore.builder(jedisPooled, embeddingModel)");
        assertThat(code).contains("MetadataField.numeric(\"kb_id\")");
        assertThat(code).contains("MetadataField.numeric(\"doc_id\")");
        assertThat(code).contains("MetadataField.tag(\"filename\")");
    }

    @Test
    @DisplayName("测试自身的文件路径假设成立（防止测试因定位失败而假通过）")
    void pathsMustResolve() {
        assertThat(Files.exists(APP_YML))
                .as("application.yml 应能被定位到：%s", APP_YML)
                .isTrue();
        assertThat(Files.exists(AI_CONFIG))
                .as("AiConfig.java 应能被定位到：%s", AI_CONFIG.toAbsolutePath())
                .isTrue();
    }

    /**
     * 去掉 YAML 的<b>独占整行</b>注释后再断言
     * <p>
     * 必要性：本测试早期直接用 {@code doesNotContain("enabled: false")} 断言
     * "1.0.0-M6 的 spring.ai.openai.embedding.enabled 死配置不得残留"，
     * 结果被 yml 注释里写的开关用法示例打挂 —— 说明注释里的配置说明被当成了真实配置。
     * 剥掉整行注释后，断言的矛头重新只对准生效的配置行（真正的死配置是实际配置行，仍会被抓到）。
     * <p>
     * 只处理独占一行的注释，<b>不</b>处理行尾注释：本工程 yml 的生效配置行没有行尾注释，
     * 宁可少剥一点，也不要误伤值里的 {@code #}（如 URL 片段、密码）。
     */
    private static String stripYamlComments(String yml) {
        return yml.replaceAll("(?m)^\\s*#.*$", "");
    }
}
