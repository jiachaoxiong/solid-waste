package com.solidwaste.common;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 实体基类 —— 所有数据库实体类继承此类，提供通用公共字段
 * <p>
 * 包含字段：
 * <ul>
 *   <li>id —— 主键，数据库自增</li>
 *   <li>createTime —— 创建时间，插入时自动填充</li>
 *   <li>updateTime —— 更新时间，插入和更新时自动填充</li>
 *   <li>createdBy —— 创建人用户ID，插入时自动填充（审计留痕）</li>
 *   <li>updatedBy —— 最后更新人用户ID，插入和更新时自动填充（审计留痕）</li>
 *   <li>deleted —— 逻辑删除标识（0-未删除，1-已删除），使用 MyBatis-Plus 逻辑删除功能</li>
 * </ul>
 * <p>
 * 审计字段由 {@link com.solidwaste.common.handler.AuditMetaObjectHandler} 从当前 JWT 身份自动填充，
 * 业务代码无需关心；匿名或系统操作（如注册、定时任务）取不到身份时保持为 null。
 * <p>
 * 实现 Serializable 接口以支持序列化和缓存
 *
 * @author solid-waste
 */
@Data
public abstract class BaseEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID —— 数据库自增主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 创建时间 —— 插入记录时由 MyBatis-Plus 自动填充当前时间
     */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /**
     * 更新时间 —— 插入和更新记录时由 MyBatis-Plus 自动填充当前时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    /**
     * 创建人用户ID —— 插入记录时自动填充当前登录用户（取 JWT 身份）
     * <p>
     * 匿名或系统操作（如用户注册、定时任务）无法确定操作人，此时保持 null。
     */
    @TableField(fill = FieldFill.INSERT)
    private Long createdBy;

    /**
     * 最后更新人用户ID —— 插入和更新记录时自动填充当前登录用户
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedBy;

    /**
     * 逻辑删除标识 —— 0-未删除，1-已删除
     * MyBatis-Plus 会自动将删除操作转换为更新此字段
     */
    @TableLogic
    private Integer deleted;
}
