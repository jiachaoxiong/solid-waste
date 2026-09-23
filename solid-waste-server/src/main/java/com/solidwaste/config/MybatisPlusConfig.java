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
 * <p>
 * <b>关键设计与约定</b>：
 * <ul>
 *   <li><b>数据库类型必须与实际数据源一致</b>：分页插件创建时即固定传入 {@link DbType#MYSQL}，
 *       它决定生成的分页方言（MySQL 为 {@code LIMIT offset, size}）。
 *       若后续把数据源换成 PostgreSQL / Oracle 而忘记同步修改这里，
 *       生成的 SQL 会不符合目标数据库语法，在运行期才暴露为 SQL 语法错误。</li>
 *   <li><b>生效方式</b>：拦截器 Bean 交给 Spring 管理后由 MyBatis-Plus 自动装配，
 *       业务代码无需手动注入。只要经由 {@code BaseMapper.selectPage(...)} 或
 *       {@code IService.page(...)} 发起查询，就会被改写为<b>物理分页</b>（数据库层 LIMIT），
 *       而不是把全表读进内存再截断。</li>
 *   <li><b>分页参数由调用方保证</b>：插件不校验页码/每页条数，也不限制单页最大条数。
 *       项目内统一由 {@code PageUtils} 在 Controller 层做归一化，
 *       业务层不要假设 page/size 一定合法。</li>
 * </ul>
 * <p>
 * <b>注意</b>：同一次查询只应发生一次分页改写。若手写 XML 的 SQL 里已经带了 {@code LIMIT}，
 * 再用 {@code Page} 包裹会导致方言被重复拼接；调用链上层层传递分页参数也容易出现
 * 「分页套分页」从而报错。
 * <p>
 * <b>注意</b>：分页查询默认是「count + list」两条 SQL（{@code Page} 的 {@code searchCount}
 * 默认为 {@code true}）。对数据量大、count 代价高的列表接口，若确实不需要总数，
 * 可调用 {@code page.setSearchCount(false)} 省掉 count；但此时 {@code page.getTotal()} 恒为 0，
 * 不要拿它做业务判断或驱动前端分页组件。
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
     * <p>
     * 生命周期：返回的拦截器由 Spring 以单例托管，随 SqlSessionFactory 一起在启动阶段完成装配，
     * 并在应用存活期间持续生效；<b>请勿</b>在运行期向其动态添加插件
     * （既非线程安全，也对已经解析缓存的 SQL 无效）。
     * <p>
     * 注意：{@link MybatisPlusInterceptor} 内部维护的是<b>有序</b>插件链，添加顺序会影响
     * 最终 SQL 的拼接结果。当同时启用分页、乐观锁、防全表更新删除等多个插件时，
     * 官方建议的顺序是「多租户 / 动态表名 → 分页、乐观锁 → SQL 性能规范、防全表更新删除」，
     * 即<b>分页插件应靠后添加</b>，切勿随意调整。
     * <p>
     * 注意：本方法每次被调用都会 new 出一个新拦截器，但 Spring 只会调用一次；
     * 不要在其它地方手动调用它来「拿一个拦截器用」。
     *
     * @return MybatisPlusInterceptor 实例
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        // 容器对象：所有 MyBatis-Plus 内部插件都必须注册到这里才会参与 SQL 处理
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 添加分页插件：指定数据库类型为 MySQL，自动生成对应的分页 SQL（LIMIT offset, size）
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        // 交还给 Spring 管理，MyBatis-Plus 的自动配置会收集该类型 Bean 并注入 SqlSessionFactory
        return interceptor;
    }
}
