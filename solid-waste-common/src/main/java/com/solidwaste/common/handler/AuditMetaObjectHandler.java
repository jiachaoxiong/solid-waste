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
 *
 * @author solid-waste
 */
@Slf4j
@Component
public class AuditMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        LocalDateTime now = LocalDateTime.now();
        // strictXxxFill 只在字段当前为 null 时填充，不会覆盖业务显式设置的值
        strictInsertFill(metaObject, "createTime", LocalDateTime.class, now);
        strictInsertFill(metaObject, "updateTime", LocalDateTime.class, now);

        Long userId = CurrentUserUtil.getUserIdOrNull();
        if (userId == null) {
            return;
        }
        strictInsertFill(metaObject, "createdBy", Long.class, userId);
        strictInsertFill(metaObject, "updatedBy", Long.class, userId);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        strictUpdateFill(metaObject, "updateTime", LocalDateTime.class, LocalDateTime.now());

        Long userId = CurrentUserUtil.getUserIdOrNull();
        if (userId == null) {
            return;
        }
        strictUpdateFill(metaObject, "updatedBy", Long.class, userId);
    }
}
