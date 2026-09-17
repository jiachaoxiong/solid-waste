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
     *
     * @return 格式为 SW + 14位时间戳 + 4位随机数的订单编号（共20位）
     */
    public static String generate() {
        // 获取当前时间并格式化为14位时间戳
        String timestamp = LocalDateTime.now().format(FORMATTER);

        // 生成4位随机数（1000-9999），使用 ThreadLocalRandom 保证线程安全
        int random = ThreadLocalRandom.current().nextInt(1000, 10000);

        return PREFIX + timestamp + random;
    }
}
