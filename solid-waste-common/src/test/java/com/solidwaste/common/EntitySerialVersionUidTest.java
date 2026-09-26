package com.solidwaste.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 实体序列化守卫 —— 每个可序列化的实体类都必须**显式声明** {@code serialVersionUID}
 * <p>
 * <b>为什么要有这条测试（2026-09-26 真实事故）</b>：
 * 处置端「企业信息」页整页空白 + 弹出 500「服务器内部错误」，而数据库里的数据完好无损。
 * 服务端日志给出的根因是：
 * <pre>
 * InvalidClassException: com.solidwaste.enterprise.entity.DisposerEnterprise;
 *   local class incompatible: stream classdesc serialVersionUID = 6524205041643599742,
 *                             local class serialVersionUID = 7394063563297719478
 * </pre>
 * {@code DisposerEnterprise} 是唯一被 {@code @Cacheable} 缓存的实体，而 Spring 的 RedisCache
 * 默认用 <b>JDK 序列化</b>保存对象。类里没有声明 {@code serialVersionUID} 时，JVM 会按
 * "字段 + 方法结构"自动算一个 —— 于是 V3 迁移给它加了个 {@code description} 字段，
 * UID 就变了，Redis 里所有历史缓存值全部无法反序列化。
 * <p>
 * 更值得注意的是：父类 {@link BaseEntity} <b>早就声明了</b> {@code serialVersionUID = 1L}，
 * 连注释都写着"固定为 1L"，子类注释里也写着"BaseEntity 的 serialVersionUID 固定为 1L"——
 * 但 {@code serialVersionUID} <b>不会被子类继承</b>，必须每个类各自声明。
 * 一个"看着已经被保护了"的误解，导致了一整页功能不可用。
 * <p>
 * 本测试直接扫源码（与前端那套字段契约测试同一思路）：<b>新增实体时忘记声明就会被拦住</b>，
 * 而不是等到某天加了字段、线上缓存集体失效才发现。
 *
 * @author solid-waste
 */
@DisplayName("实体序列化守卫：必须显式声明 serialVersionUID")
class EntitySerialVersionUidTest {

    /** 实体类的声明形态：继承 BaseEntity，或自己实现 Serializable（如 AiConversation） */
    private static final Pattern ENTITY_DECLARATION =
            Pattern.compile("^public class \\w+ (?:extends BaseEntity|implements Serializable) \\{", Pattern.MULTILINE);

    /** 显式声明的版本号 */
    private static final Pattern EXPLICIT_UID =
            Pattern.compile("private\\s+static\\s+final\\s+long\\s+serialVersionUID\\s*=");

    @Test
    @DisplayName("每个实体类都必须显式声明 serialVersionUID（否则加字段就会让历史缓存全部失效）")
    void everyEntityDeclaresSerialVersionUid() throws IOException {
        List<Path> entities = findEntitySources();
        // 自检：扫描器本身必须真的找到东西，否则"扫不到所以通过"是假绿
        assertThat(entities)
                .as("应能在仓库中找到实体类源码（扫描逻辑或目录结构变化时需同步修改本测试）")
                .hasSizeGreaterThanOrEqualTo(8);

        List<String> missing = new ArrayList<>();
        for (Path entity : entities) {
            String source = Files.readString(entity, StandardCharsets.UTF_8);
            if (!ENTITY_DECLARATION.matcher(source).find()) {
                continue;
            }
            if (!EXPLICIT_UID.matcher(source).find()) {
                missing.add(entity.getFileName().toString());
            }
        }

        assertThat(missing)
                .as("""
                        这些实体类没有显式声明 serialVersionUID。
                        serialVersionUID 不会被父类继承：省略它，JVM 会按字段结构自动计算，
                        于是"给实体加一个字段"就会让 Redis 里的历史缓存值全部反序列化失败
                        （2026-09-26 的「企业信息」500 就是这么来的）。
                        修法：在类体第一行加 `private static final long serialVersionUID = 1L;`""")
                .isEmpty();
    }

    /**
     * 找到仓库内全部实体类源码
     * <p>
     * 运行 {@code mvn test} 时的工作目录是<b>模块目录</b>（如 {@code solid-waste-common}），
     * 因此这里向上回溯到包含 {@code solid-waste-common} 子目录的那一层作为仓库根，
     * 再扫描各模块 {@code src/main/java} 下的 {@code entity} 包。
     *
     * @return 实体源码路径；找不到仓库根时返回空列表（由调用方的自检断言兜住）
     */
    private List<Path> findEntitySources() throws IOException {
        Path repoRoot = Paths.get("").toAbsolutePath();
        while (repoRoot != null && !Files.isDirectory(repoRoot.resolve("solid-waste-common"))) {
            repoRoot = repoRoot.getParent();
        }
        if (repoRoot == null) {
            return List.of();
        }

        // 只遍历各模块的 src/main/java —— 避免走进 node_modules / target 这类大目录
        List<Path> javaRoots;
        try (Stream<Path> modules = Files.list(repoRoot)) {
            javaRoots = modules
                    .filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().startsWith("solid-waste"))
                    .map(p -> p.resolve(Path.of("src", "main", "java")))
                    .filter(Files::isDirectory)
                    .toList();
        }

        List<Path> found = new ArrayList<>();
        for (Path javaRoot : javaRoots) {
            try (Stream<Path> files = Files.walk(javaRoot)) {
                files.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".java"))
                        // 只看 entity 包下的类
                        .filter(p -> p.getParent() != null
                                && "entity".equals(p.getParent().getFileName().toString()))
                        .forEach(found::add);
            }
        }
        return found;
    }
}
