package org.example.types.design.framework.link;

import org.example.types.design.framework.link.model1.AbstractLogicLink;
import org.example.types.design.framework.link.model2.BusinessLinkedList;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.example.types.design.framework.link.model2.LinkArmory;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 责任链两版模板的对照示例。
 * <p>
 * 同一组规则 —— 用户校验 → 额度校验 → 尾节点收口，
 * 分别用 model1（节点即链）和 model2（链表容器）实现一遍。
 * 跑完看控制台输出的 trace，就能看清两种链的行走方式差异。
 * </p>
 * <p>
 * 节点对链的三种「表态」在两个模型里语义一致：
 * <ul>
 *   <li>return next(cmd, ctx) —— 我干完了，继续（model1 递归交接 / model2 返回 null 由链表继续）</li>
 *   <li>return 非 null 结果 —— 链在此终止，该结果即整条链的返回值</li>
 *   <li>throw 异常 —— 链中断，异常向上冒给调用方</li>
 * </ul>
 * </p>
 */
class LinkExampleTest {

    // ==================== 两个模型共用的样例类型 ====================

    /** T：请求参数，链上只读 */
    static class RuleCommand {
        private final String userId;
        private final int quota;

        RuleCommand(String userId, int quota) {
            this.userId = userId;
            this.quota = quota;
        }

        String getUserId() {
            return userId;
        }

        int getQuota() {
            return quota;
        }
    }

    /** D：链上共享的动态上下文 —— 节点边走边写，链外也能读 */
    static class RuleContext {
        private final List<String> trace = new ArrayList<>();

        void mark(String step) {
            trace.add(step);
        }

        List<String> getTrace() {
            return trace;
        }
    }

    /** R：链的返回结果 */
    static class RuleBack {
        private final String from;

        RuleBack(String from) {
            this.from = from;
        }

        String getFrom() {
            return from;
        }
    }

    // ==================== model1：节点即链（next 存在节点字段里） ====================

    /** 规则1：用户校验，通过则交给下一个节点 */
    static class M1UserRuleNode extends AbstractLogicLink<RuleCommand, RuleContext, RuleBack> {
        @Override
        public RuleBack apply(RuleCommand cmd, RuleContext ctx) throws Exception {
            ctx.mark("1:用户校验");
            return next(cmd, ctx);                    // 交给下一个节点（递归下降）
        }

        @Override
        public String toString() {
            return "用户校验";
        }
    }

    /** 规则2：额度校验，额度不足则直接返回结果 —— 整条链在此短路 */
    static class M1QuotaRuleNode extends AbstractLogicLink<RuleCommand, RuleContext, RuleBack> {
        @Override
        public RuleBack apply(RuleCommand cmd, RuleContext ctx) throws Exception {
            ctx.mark("2:额度校验");
            if (cmd.getQuota() <= 0) {
                return new RuleBack("额度不足，链在节点2终止");    // 非 null → 短路
            }
            return next(cmd, ctx);
        }

        @Override
        public String toString() {
            return "额度校验";
        }
    }

    /** 尾节点：链的收口，直接返回结果。注意它绝不能调 next() —— next 为 null 会 NPE */
    static class M1EndNode extends AbstractLogicLink<RuleCommand, RuleContext, RuleBack> {
        @Override
        public RuleBack apply(RuleCommand cmd, RuleContext ctx) throws Exception {
            ctx.mark("3:尾节点收口");
            return new RuleBack("全部规则通过");
        }

        @Override
        public String toString() {
            return "尾节点收口";
        }
    }

    // ==================== model2：拓扑由链表容器持有（节点无状态） ====================

    /** 规则1：与 model1 同一件事，只是实现 ILogicHandler，节点不保存 next */
    static class M2UserRuleHandler implements ILogicHandler<RuleCommand, RuleContext, RuleBack> {
        @Override
        public RuleBack apply(RuleCommand cmd, RuleContext ctx) throws Exception {
            ctx.mark("1:用户校验");
            return next(cmd, ctx);                    // 默认返回 null → 链表继续走下一个
        }

        @Override
        public String toString() {
            return "用户校验";
        }
    }

    /** 规则2：额度校验，同 model1 语义 */
    static class M2QuotaRuleHandler implements ILogicHandler<RuleCommand, RuleContext, RuleBack> {
        @Override
        public RuleBack apply(RuleCommand cmd, RuleContext ctx) throws Exception {
            ctx.mark("2:额度校验");
            if (cmd.getQuota() <= 0) {
                return new RuleBack("额度不足，链在节点2终止");
            }
            return next(cmd, ctx);
        }

        @Override
        public String toString() {
            return "额度校验";
        }
    }

    /** 尾节点：收口。model2 里尾节点返回结果即可，不存在「忘记调 next 而 NPE」的风险 */
    static class M2EndHandler implements ILogicHandler<RuleCommand, RuleContext, RuleBack> {
        @Override
        public RuleBack apply(RuleCommand cmd, RuleContext ctx) throws Exception {
            ctx.mark("3:尾节点收口");
            return new RuleBack("全部规则通过");
        }

        @Override
        public String toString() {
            return "尾节点收口";
        }
    }

    // ==================== model1 示例 ====================

    @Test
    void model1_流式装配_完整走链() throws Exception {
        M1UserRuleNode head = new M1UserRuleNode();
        // appendNext 返回「被挂上去的节点」，所以一行就能串起整条链
        head.appendNext(new M1QuotaRuleNode()).appendNext(new M1EndNode());

        RuleContext ctx = new RuleContext();
        RuleBack back = head.apply(new RuleCommand("U001", 5), ctx);    // 链头代表整条链

        System.out.println("model1 完整 trace = " + ctx.getTrace());
        assertEquals(3, ctx.getTrace().size());
        assertEquals("全部规则通过", back.getFrom());
    }

    @Test
    void model1_中间节点返回结果_链短路() throws Exception {
        M1UserRuleNode head = new M1UserRuleNode();
        head.appendNext(new M1QuotaRuleNode()).appendNext(new M1EndNode());

        RuleContext ctx = new RuleContext();
        RuleBack back = head.apply(new RuleCommand("U001", 0), ctx);    // quota=0

        System.out.println("model1 短路 trace = " + ctx.getTrace());
        assertEquals(2, ctx.getTrace().size());                        // 尾节点没跑
        assertEquals("额度不足，链在节点2终止", back.getFrom());
    }

    /**
     * model1 的经典坑：同一节点的 next 是实例字段，二次 appendNext 会覆盖上一次挂接。
     * 这就是「Spring 单例节点 + 多处装配 = 后调者赢」的复现，
     * 也正是你截图里 openLogicLink() / openLogicLink2() 互相顶掉的原因。
     */
    @Test
    void model1_同一节点二次挂接_后一次覆盖前一次() throws Exception {
        M1UserRuleNode a = new M1UserRuleNode();
        M1QuotaRuleNode b = new M1QuotaRuleNode();
        M1EndNode c = new M1EndNode();

        a.appendNext(b);    // 第一次装配：a → b
        a.appendNext(c);    // 第二次装配：a.next 被覆盖成 c，b 被顶掉！

        RuleContext ctx = new RuleContext();
        a.apply(new RuleCommand("U001", 5), ctx);

        System.out.println("model1 覆盖 trace = " + ctx.getTrace());
        assertEquals(2, ctx.getTrace().size());                        // 只有 1、3
        assertFalse(ctx.getTrace().contains("2:额度校验"));             // 规则2 被顶掉了
    }

    // ==================== model2 示例 ====================

    @Test
    void model2_装配器_完整走链() throws Exception {
        LinkArmory<RuleCommand, RuleContext, RuleBack> armory = new LinkArmory<>(
                "规则链", new M2UserRuleHandler(), new M2QuotaRuleHandler(), new M2EndHandler());
        BusinessLinkedList<RuleCommand, RuleContext, RuleBack> chain = armory.getLogicLink();

        chain.printLinkList();    // 链全景可见 —— model1 没有这个能力

        RuleContext ctx = new RuleContext();
        RuleBack back = chain.apply(new RuleCommand("U001", 5), ctx);

        System.out.println("model2 完整 trace = " + ctx.getTrace());
        assertEquals(3, ctx.getTrace().size());
        assertEquals("全部规则通过", back.getFrom());
    }

    @Test
    void model2_中间节点返回结果_链短路() throws Exception {
        BusinessLinkedList<RuleCommand, RuleContext, RuleBack> chain = new LinkArmory<RuleCommand, RuleContext, RuleBack>(
                "规则链", new M2UserRuleHandler(), new M2QuotaRuleHandler(), new M2EndHandler()).getLogicLink();

        RuleContext ctx = new RuleContext();
        RuleBack back = chain.apply(new RuleCommand("U001", 0), ctx);

        System.out.println("model2 短路 trace = " + ctx.getTrace());
        assertEquals(2, ctx.getTrace().size());
        assertEquals("额度不足，链在节点2终止", back.getFrom());
    }

    /** model2 的核心优势：节点无状态，同一个 handler 实例可以同时进多条链互不干扰 */
    @Test
    void model2_同一节点可复用进多条链() throws Exception {
        M2UserRuleHandler shared = new M2UserRuleHandler();    // 同一个实例

        BusinessLinkedList<RuleCommand, RuleContext, RuleBack> chain1 = new LinkArmory<>(
                "链1", shared, new M2QuotaRuleHandler(), new M2EndHandler()).getLogicLink();
        BusinessLinkedList<RuleCommand, RuleContext, RuleBack> chain2 = new LinkArmory<>(
                "链2", shared, new M2EndHandler()).getLogicLink();    // 链2 没有额度校验

        RuleContext ctx1 = new RuleContext();
        RuleContext ctx2 = new RuleContext();
        chain1.apply(new RuleCommand("U001", 5), ctx1);
        chain2.apply(new RuleCommand("U001", 5), ctx2);

        System.out.println("model2 链1 trace = " + ctx1.getTrace());
        System.out.println("model2 链2 trace = " + ctx2.getTrace());
        assertEquals(List.of("1:用户校验", "2:额度校验", "3:尾节点收口"), ctx1.getTrace());
        assertEquals(List.of("1:用户校验", "3:尾节点收口"), ctx2.getTrace());
    }
}
