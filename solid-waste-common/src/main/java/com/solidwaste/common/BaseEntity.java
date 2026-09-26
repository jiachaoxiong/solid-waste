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
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li>子类<b>必须</b>使用 {@code @EqualsAndHashCode(callSuper = true)}（Lombok 默认只比较子类字段），
 *       否则两个 id 不同、其余字段相同的对象可能被判为相等，放进 {@code Set} 或做去重时出错。
 *       本工程各实体现已统一遵循该约定，新增实体时请照抄，不要遗漏 {@code callSuper = true}。</li>
 *   <li>{@code @Data} 会为实体生成基于<b>全部字段</b>的 {@code toString()}。若在日志中直接打印实体，
 *       会把所有业务字段（含可能的联系方式）写进日志，敏感场景请只打印 id。</li>
 *   <li>本类是抽象类且<b>没有无参构造以外的约束</b>，但 MyBatis-Plus 要求实体具备无参构造，
 *       因此子类不要用 {@code @AllArgsConstructor} 取代默认构造器。</li>
 *   <li>{@code serialVersionUID} 固定为 1L：<b>但子类不会继承这个值</b> ——
 *       {@code serialVersionUID} 是<b>每个可序列化类各自计算</b>的，父类声明了也保护不了子类。
 *       因此<b>每个实体类都必须自己显式声明</b>（本工程已全部补齐，并由
 *       {@code EntitySerialVersionUidTest} 强制检查）。否则 JVM 会按字段/方法结构自动算，
 *       <b>给实体加一个字段就会让 Redis 里的历史缓存值全部反序列化失败</b> ——
 *       2026-09-26 的「企业信息」500 正是这么发生的（当时{@code DisposerEnterprise}
 *       没有声明，V3 加了 {@code description} 字段；而父类注释里恰好写着"固定为 1L"，
 *       让人误以为已经被保护了）。缓存故障的兜底见 {@code CacheConfig}。</li>
 *   <li>本类虽然实现了 {@code Serializable}，但<b>只有被缓存的实体才真正需要序列化</b>；
 *       序列化的是整个对象图（含父类字段），因此改动父类字段同样会让旧缓存失效 ——
 *       这也是"必须显式声明 UID"的原因：显式 UID 下新增字段是兼容的，缺失字段留空、多余字段忽略。</li>
 *   <li>逻辑删除只对 MyBatis-Plus 生成的 SQL 生效，手写 SQL 必须自行带上 {@code deleted = 0} 条件。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Data
public abstract class BaseEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID —— 数据库自增主键
     * <p>
     * {@code IdType.AUTO} 表示由数据库自增生成，插入后 MyBatis-Plus 会把
     * {@code useGeneratedKeys} 回填的 id 写回对象，因此 {@code insert} 之后即可直接取 id。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 创建时间 —— 插入记录时由 MyBatis-Plus 自动填充当前时间
     * <p>
     * 填充发生在应用进程内（见 {@code AuditMetaObjectHandler}），因此取的是<b>应用服务器时间</b>；
     * 多实例部署时请确保各节点时间同步（NTP），否则同一批数据的时间会出现跳变。
     */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /**
     * 更新时间 —— 插入和更新记录时由 MyBatis-Plus 自动填充当前时间
     * <p>
     * 仅在通过 MyBatis-Plus 的 update 方法更新时生效；手写 SQL 不会触发填充。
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
     * <p>
     * 与 {@code createdBy} 同源（都取自 JWT 身份），
     * 注意该字段记录的是<b>最后一次</b>操作人，历史轨迹需依赖独立的操作日志表。
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedBy;

    /**
     * 逻辑删除标识 —— 0-未删除，1-已删除
     * MyBatis-Plus 会自动将删除操作转换为更新此字段
     * <p>
     * 使用 {@code Integer} 而非基本类型 {@code int}：仅在 ORM 需要写入时赋值，
     * 查询未显式指定该列时保持 null，避免装箱造成的全表写入。
     * <p>
     * 注意：逻辑删除后记录仍在表中，唯一索引（如企业统一社会信用代码）会与已删除数据冲突，
     * 这类字段的唯一约束需在业务层另行校验。
     */
    @TableLogic
    private Integer deleted;
}
