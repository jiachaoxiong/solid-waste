package com.solidwaste.ai.tool;

/**
 * AI 工具（function calling）标记接口 —— 业务模块向 AI 助手贡献可调用能力的唯一入口
 * <p>
 * <b>为什么需要这个接口</b>：{@code AiConfig} 构造 {@code ChatClient} 时需要把所有工具注册进去，
 * 但 AI 模块（{@code solid-waste-ai}）<b>不应该依赖任何业务模块</b> ——
 * 否则"AI 能力"与"业务统计"会纠缠成双向依赖。
 * 因此这里只定义一个空标记：业务模块实现它并声明为 Spring Bean，
 * {@code AiConfig} 按类型收集全部实现并统一注册给模型。
 * <p>
 * <b>怎么新增一个工具</b>
 * <ol>
 *   <li>在<b>能同时看到 spring-ai 与目标业务服务的模块</b>里写一个 {@code @Component} 类
 *       （当前是 {@code solid-waste-server}，它同时依赖 ai 与 statistics）；</li>
 *   <li>让它实现本接口；</li>
 *   <li>在方法上标注 {@code org.springframework.ai.tool.annotation.Tool}，
 *       参数上用 {@code @ToolParam} 描述含义。</li>
 * </ol>
 * 不需要改动 {@code AiConfig} —— 新 Bean 会被自动收集。
 * <p>
 * <b>⚠️ 安全约束（新增工具前必读）</b>：{@code /api/public/ai/chat} 是<b>匿名接口</b>，
 * 模型可以自主决定是否、以及调用多少次工具，因此工具<b>绝不能</b>：
 * <ul>
 *   <li>返回个人身份信息（手机号、身份证、联系人、账号等）；</li>
 *   <li>返回"某个用户/企业自己的"数据 —— 匿名调用方没有身份，任何"我的"语义都会串号；</li>
 *   <li>产生写操作或副作用（工具调用没有二次确认，模型可以直接触发）。</li>
 * </ul>
 * 只暴露<b>平台级聚合统计</b>是刻意的设计边界，不是实现偷懒。
 * <p>
 * <b>成本提示</b>：一次用户提问若触发工具调用，会产生<b>多轮</b> LLM 请求
 * （模型 → 工具 → 模型…），token 消耗与延迟都高于普通问答。
 * {@code AiController} 的限流按"请求数"计数，不按 LLM 轮次计数，
 * 因此工具越多、可用工具越宽泛，单次提问的成本上限越高。
 *
 * @see com.solidwaste.tool.StatisticsTools 当前的唯一实现（平台统计类工具）
 */
public interface AiTool {
}
