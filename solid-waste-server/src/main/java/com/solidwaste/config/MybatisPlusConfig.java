package com.solidwaste.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置 —— 注册插件和拦截器，增强 ORM 功能
 * <p>
 * 当前配置的插件：
 * <ul>
 *   <li><b>分页插件（PaginationInnerInterceptor）</b>：支持物理分页，自动拦截分页查询并改写 SQL</li>
 * </ul>
 * <p>
 * 使用示例：
 * <pre>
 * Page&lt;User&gt; page = new Page&lt;&gt;(1, 10); // 第1页，每页10条
 * userMapper.selectPage(page, queryWrapper);
 * // page.getRecords() —— 当前页数据
 * // page.getTotal() —— 总记录数
 * </pre>
 * <p>
 * 可扩展的插件：乐观锁插件、防全表更新删除插件、SQL 性能规范插件等
 *
 * @author solid-waste
 */
@Configuration
public class MybatisPlusConfig {

    /**
     * MyBatis-Plus 核心拦截器 —— 统一管理所有插件
     * <p>
     * 通过 addInnerInterceptor 方法添加内部拦截器（插件），
     * 多个插件按添加顺序依次执行。
     *
     * @return MybatisPlusInterceptor 实例
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 添加分页插件：指定数据库类型为 MySQL，自动生成对应的分页 SQL（LIMIT offset, size）
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }
}
