package com.solidwaste.common.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 处置订单编号生成器 —— 生成全局唯一的订单编号
 * <p>
 * 编号格式：SW + 时间戳(14位) + 随机数(4位)
 * <p>
 * 示例：SW20260804153025 + 1234 = SW202608041530251234
 * <ul>
 *   <li>SW —— 固定前缀，表示 Solid Waste（固废）</li>
 *   <li>yyyyMMddHHmmss —— 14位时间戳，精确到秒，保证时间维度上的顺序性</li>
 *   <li>4位随机数(1000-9999) —— 降低同一秒内产生重复编号的概率</li>
 * </ul>
 * <p>
 * 线程安全：使用 {@link ThreadLocalRandom} 避免多线程竞争
 * <p>
 * <b>唯一性的真实边界（重要）</b>：本方案靠"秒级时间戳 + 4 位随机数"来降低重号概率，
 * 同一秒内可表达 9000 个不同编号，<b>理论上仍可能碰撞</b>（生日问题：同一秒内几百单即可观
 * 察到碰撞），且不同实例之间也没有协调机制。因此：
 * <ul>
 *   <li>数据库 {@code order_no} 上应当有唯一索引作为最终防线，插入冲突即视为异常并重试；</li>
 *   <li>不要把它当作分布式唯一 ID（如雪花算法）使用，也不要用它做分库分表的路由键；</li>
 *   <li>编号<b>依赖本机时间</b>，多节点时钟回拨可能生成"更小"的编号，按编号排序不等于按时间排序。</li>
 * </ul>
 * <p>
 * 本类未声明私有构造器，请一律以 {@code OrderNoGenerator.generate()} 的静态方式调用。
 *
 * @author solid-waste
 */
public class OrderNoGenerator {

    /**
     * 订单编号前缀 —— SW 代表 Solid Waste（固废）
     */
    private static final String PREFIX = "SW";

    /**
     * 时间戳格式化器 —— 精确到秒的14位时间戳
     */
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /**
     * 生成唯一的订单编号
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>无入参、无副作用，<b>不会</b>查询数据库判断是否已存在，因此"唯一"只是概率意义上的，
     *       真正的唯一性由数据库唯一索引兜底。</li>
     *   <li>{@link DateTimeFormatter} 是<b>线程安全</b>的（与 {@code SimpleDateFormat} 不同），
     *       所以可以安全地作为静态常量复用，无需每次创建。</li>
     *   <li>返回值总长度为 20 位，入库前请确认列宽足够（{@code VARCHAR(32)} 及以上）。</li>
     * </ul>
     *
     * @return 格式为 SW + 14位时间戳 + 4位随机数的订单编号（共20位），永不为 null
     */
    public static String generate() {
        // 获取当前时间并格式化为14位时间戳
        String timestamp = LocalDateTime.now().format(FORMATTER);

        // 生成4位随机数（1000-9999），使用 ThreadLocalRandom 保证线程安全
        // 下界取 1000（而非 0）是为了保证恒为 4 位，使编号长度固定便于校验与展示
        int random = ThreadLocalRandom.current().nextInt(1000, 10000);

        return PREFIX + timestamp + random;
    }
}
