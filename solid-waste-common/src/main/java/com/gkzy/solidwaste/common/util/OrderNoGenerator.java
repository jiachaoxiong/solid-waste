package com.gkzy.solidwaste.common.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 处置订单编号生成器
 * 格式: SW + yyyyMMddHHmmss + 4位随机数
 */
public class OrderNoGenerator {

    private static final String PREFIX = "SW";
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    public static String generate() {
        String timestamp = LocalDateTime.now().format(FORMATTER);
        int random = ThreadLocalRandom.current().nextInt(1000, 10000);
        return PREFIX + timestamp + random;
    }
}
