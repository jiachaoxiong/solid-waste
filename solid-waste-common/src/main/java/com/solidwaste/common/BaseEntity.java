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
 *   <li>deleted —— 逻辑删除标识（0-未删除，1-已删除），使用 MyBatis-Plus 逻辑删除功能</li>
 * </ul>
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
     * 逻辑删除标识 —— 0-未删除，1-已删除
     * MyBatis-Plus 会自动将删除操作转换为更新此字段
     */
    @TableLogic
    private Integer deleted;
}
