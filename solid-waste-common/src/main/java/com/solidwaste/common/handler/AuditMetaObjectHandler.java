package com.solidwaste.common.handler;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.solidwaste.common.util.CurrentUserUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * MyBatis-Plus 自动填充处理器 —— 负责时间字段与审计字段。
 * <p>
 * <b>1. 时间字段（顺带修复的既有缺陷）</b><br>
 * {@link com.solidwaste.common.BaseEntity} 早已声明 {@code @TableField(fill = FieldFill.INSERT/INSERT_UPDATE)}，
 * 但项目此前<b>并不存在</b> MetaObjectHandler 实现，这两个注解形同虚设：字段从未被填充，
 * 只能依赖数据库默认值，而部分表（如 {@code t_waste_info}）没有设置默认值 ——
 * 实测这些表的 {@code create_time} / {@code update_time} 长期为 NULL。
 * 在此一并填充。
 * <p>
 * <b>2. 审计字段（P1-3）</b><br>
 * 为 {@code createdBy} / {@code updatedBy} 赋值，取值来源是当前 JWT 身份。
 * <b>取不到身份时保持 null</b>：注册、定时任务等场景没有"操作人"概念，
 * 不应硬编码为 0 或 1 污染审计数据。查询时需注意 {@code created_by IS NULL} 的含义。
 * <p>
 * <b>3. 线程安全与生效范围</b><br>
 * 本类被声明为 Spring 单例 Bean，且自身<b>不持有任何可变状态</b>（每次调用只使用局部变量），
 * 因此多个线程/请求并发调用是安全的；请勿在此类中新增实例字段来缓存数据。
 * <p>
 * 该处理器只会对 MyBatis-Plus 的 {@code insert} / {@code update} 系列方法生效，
 * 手写 XML 中的 INSERT / UPDATE 语句<b>不经过</b>本处理器，时间与审计字段需要 SQL 自行维护。
 *
 * @author solid-waste
 */
@Slf4j
@Component
public class AuditMetaObjectHandler implements MetaObjectHandler {

    /**
     * 插入时的自动填充 —— 补齐创建时间、更新时间与创建人/更新人。
     * <p>
     * 只在字段为 null 时写入，业务代码若已显式赋值则以业务值为准。
     * <p>
     * 注意：无法从安全上下文取到用户身份（注册、定时任务、匿名接口）时，
     * 仅跳过审计字段的填充并<b>静默返回</b> —— 时间字段在此之前已经填好，不会受影响。
     *
     * @param metaObject MyBatis-Plus 暴露的实体元对象，由框架回调时传入，调用方无需关心
     */
    @Override
    public void insertFill(MetaObject metaObject) {
        LocalDateTime now = LocalDateTime.now();
        // strictXxxFill 只在字段当前为 null 时填充，不会覆盖业务显式设置的值
        strictInsertFill(metaObject, "createTime", LocalDateTime.class, now);
        strictInsertFill(metaObject, "updateTime", LocalDateTime.class, now);

        // 从 SecurityContext 读取当前登录用户；取不到说明是非登录态调用
        Long userId = CurrentUserUtil.getUserIdOrNull();
        if (userId == null) {
            // 无操作人概念（注册、定时任务），保持 createdBy/updatedBy 为 null 而不伪造值
            return;
        }
        strictInsertFill(metaObject, "createdBy", Long.class, userId);
        strictInsertFill(metaObject, "updatedBy", Long.class, userId);
    }

    /**
     * 更新时的自动填充 —— 刷新更新时间与最后更新人。
     * <p>
     * 注意：{@code createTime} / {@code createdBy} 在此<b>刻意不填充</b>，
     * 否则每次更新都会把创建信息覆盖成"现在"，使审计留痕失去意义。
     *
     * @param metaObject MyBatis-Plus 暴露的实体元对象，由框架回调时传入，调用方无需关心
     */
    @Override
    public void updateFill(MetaObject metaObject) {
        // 更新时间每次都刷新，使用 strictUpdateFill 避免覆盖业务显式传入的时间
        strictUpdateFill(metaObject, "updateTime", LocalDateTime.class, LocalDateTime.now());

        Long userId = CurrentUserUtil.getUserIdOrNull();
        if (userId == null) {
            // 同样地，非登录态更新只刷新时间，不写入 updatedBy
            return;
        }
        strictUpdateFill(metaObject, "updatedBy", Long.class, userId);
    }
}
