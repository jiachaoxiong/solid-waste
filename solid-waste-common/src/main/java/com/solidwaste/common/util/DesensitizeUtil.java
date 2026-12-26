package com.solidwaste.common.util;

/**
 * 敏感字段脱敏工具 —— 供<b>公开接口</b>在出参前对联系方式做掩码
 * <p>
 * <b>为什么需要它</b>：项目的公开接口（{@code /api/public/**}）匿名可访问，
 * 而 README 第七节明确要求「公开接口请勿在其中返回联系方式等敏感字段」。
 * 修复前 {@code /api/public/enterprise/{type}/{id}}、{@code /api/public/waste/list}、
 * {@code /api/public/waste/{id}} 三个入口都<b>原样</b>返回企业联系人手机号，
 * 匿名调用方可用脚本批量爬取全部企业的联系方式。
 * <p>
 * <b>为什么脱敏而不是直接不返回</b>：这三个页面的产品形态是「看到感兴趣的固废/企业，
 * 能知道大概联系方式再决定是否注册」—— 完全去掉会让公开门户失去价值。
 * 掩码保留了「前 3 后 4」的可辨识度，足以让用户判断「这是我认识的那家吗」，
 * 但不足以被用于批量营销或骚扰。
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li><b>只在公开出口调用</b>：登录后的企业端 / 管理端接口<b>不应</b>脱敏 ——
 *       业务方需要完整号码才能联系对方。脱敏是「出口属性」，不是「数据属性」，
 *       因此不做在实体或 VO 上，而是由 Controller 在返回前显式处理。</li>
 *   <li><b>格式非法时整串掩码</b>：不猜测哪几位是有效数字。
 *       历史数据里可能存着带区号的固话、带空格的手机号等，
 *       对这些值做「前 3 后 4」会掩错位置、反而泄露更多。</li>
 *   <li><b>null 与空串原样返回</b>：不制造 {@code "***"} 这种看起来像「有值」的假数据，
 *       前端需要能区分「没填」与「被隐藏」。</li>
 *   <li>本类是 {@code final} 且构造器私有，不可实例化、不可继承，符合工具类约定。</li>
 * </ul>
 *
 * @author solid-waste
 */
public final class DesensitizeUtil {

    /** 中国大陆手机号长度 */
    private static final int MOBILE_LENGTH = 11;

    /** 掩码字符 */
    private static final String MASK = "****";

    /** 格式非法时的整串掩码 */
    private static final String FULL_MASK = "***********";

    /**
     * 私有构造器 —— 工具类禁止实例化
     */
    private DesensitizeUtil() {
    }

    /**
     * 手机号脱敏 —— 保留前 3 位与后 4 位，中间 4 位掩码
     * <p>
     * {@code 13800138000} → {@code 138****8000}
     * <p>
     * <b>注意</b>：只接受恰好 11 位、且全部为数字的输入。其余情况（固话、带区号、
     * 带空格或连字符、长度不符）一律整串掩码 —— 对无法确定有效位数的值做部分掩码，
     * 掩错位置反而会泄露更多信息。
     *
     * @param phone 原始手机号，可为 null
     * @return 脱敏后的字符串；入参为 null 或空串时<b>原样返回</b>
     *         （不制造看起来像有值的假数据）
     */
    public static String maskPhone(String phone) {
        if (phone == null || phone.isEmpty()) {
            return phone;
        }
        // 长度不符或含非数字字符：无法判断哪几位该保留，整串掩码
        if (phone.length() != MOBILE_LENGTH || !isAllDigits(phone)) {
            return FULL_MASK;
        }
        return phone.substring(0, 3) + MASK + phone.substring(7);
    }

    /**
     * 判断字符串是否全部由 <b>ASCII</b> 数字（0-9）组成
     * <p>
     * <b>为什么不用 {@code Character.isDigit}</b>：它对<b>全角数字</b>
     * （{@code ０}～{@code ９}）与其它 Unicode 数字同样返回 true。
     * 全角手机号长度恰好也是 11 位，一旦被当作合法号码走「前 3 后 4」分支，
     * 掩码后仍会留下 7 位原字符 —— 脱敏强度明显不足。
     * 因此这里显式限定为 {@code '0'..'9'}，把全角数字归入「格式非法」整串掩码。
     * <p>
     * 也不使用 {@code Long.parseLong}：它会接受 {@code "+138..."}、{@code "-1"}
     * 这类带符号写法，并可能因溢出抛异常；这里要的是「11 个字符全是 0-9」。
     *
     * @param value 待判断的字符串，不可为 null
     * @return true-全部为 ASCII 数字字符
     */
    private static boolean isAllDigits(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
