package com.solidwaste;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SolidWasteApplication 启动类单元测试
 * <p>
 * 由于完整 Spring 上下文加载需要数据库、Redis、向量存储等外部依赖，
 * 本测试仅验证核心类存在和基本属性，不加载完整 IoC 容器。
 * 集成测试应在具备外部依赖的环境中运行（如 CI/CD Pipeline）。
 *
 * @author solid-waste
 */
@DisplayName("SolidWasteApplication 启动类测试")
class SolidWasteApplicationTest {

    @Test
    @DisplayName("主启动类上应标注 @SpringBootApplication 注解")
    void mainClass_ShouldHaveSpringBootApplicationAnnotation() {
        // 验证主启动类上标注了 @SpringBootApplication 注解
        boolean hasAnnotation = SolidWasteApplication.class.isAnnotationPresent(
                org.springframework.boot.autoconfigure.SpringBootApplication.class);
        assertThat(hasAnnotation).isTrue();
    }

    @Test
    @DisplayName("主启动类类名正确")
    void mainClass_ShouldHaveCorrectClassName() {
        assertThat(SolidWasteApplication.class.getSimpleName())
                .isEqualTo("SolidWasteApplication");
    }

    @Test
    @DisplayName("主启动类包名应为 com.solidwaste")
    void mainClass_ShouldBeInCorrectPackage() {
        assertThat(SolidWasteApplication.class.getPackageName())
                .isEqualTo("com.solidwaste");
    }
}
