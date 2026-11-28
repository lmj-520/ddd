package org.example.types.design.framework.link;

import org.example.types.design.framework.link.model1.AbstractLogicLink;
import org.example.types.design.framework.link.model2.BusinessLinkedList;
import org.example.types.design.framework.link.model2.LinkArmory;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 最小责任链示例：不写任何嵌套类 —— model1 用匿名类、model2 用 lambda，
 * 每个测试十几行，跑完看控制台输出就能理解链怎么走。
 * <p>
 * 完整对照版（覆盖、复用、短路六种场景）见 {@link LinkExampleTest}。
 * </p>
 */
class MiniLinkExampleTest {

    /**
     * model1：节点即链 —— 匿名类造两个节点，流式装配。
     * D 用 Void（不需要上下文时传 null 即可）。
     */
    @Test
    void model1_最小链() throws Exception {
        AbstractLogicLink<String, Void, String> head = new AbstractLogicLink<String, Void, String>() {   // 节点1：参数校验
            @Override
            public String apply(String cmd, Void ctx) throws Exception {
                return cmd == null || cmd.isEmpty()
                        ? "参数为空，链终止"     // 非 null → 链在此收口
                        : next(cmd, ctx);       // 交给下一个节点
            }
        };
        head.appendNext(new AbstractLogicLink<String, Void, String>() {                                 // 节点2：尾节点，直接收口
            @Override
            public String apply(String cmd, Void ctx) throws Exception {
                return "校验通过:" + cmd;
            }
        });

        String r1 = head.apply("xiaofuge", null);   // 走完全链
        String r2 = head.apply("", null);           // 在节点1就收口
        System.out.println("model1 → " + r1);
        System.out.println("model1 → " + r2);

        assertEquals("校验通过:xiaofuge", r1);
        assertEquals("参数为空，链终止", r2);
    }

    /**
     * model2：链表容器 —— 节点是 lambda，装配器一行成链，顺序即执行顺序。
     * D 用 Map 演示「节点边走边攒数据，链外可读」。
     */
    @Test
    void model2_最小链() throws Exception {
        BusinessLinkedList<String, Map<String, Object>, String> chain =
                new LinkArmory<String, Map<String, Object>, String>(
                        "下单校验链",
                        (cmd, ctx) -> {                                       // 节点1：参数校验
                            ctx.put("step", "参数校验");
                            return cmd == null || cmd.isEmpty() ? "参数为空，链终止" : null;   // null → 继续
                        },
                        (cmd, ctx) -> {                                       // 节点2：黑名单校验
                            ctx.put("step", "黑名单校验");
                            return "root".equals(cmd) ? "黑名单用户，链终止" : null;
                        },
                        (cmd, ctx) -> "校验通过:" + cmd                       // 节点3：尾节点，返回值即整条链结果
                ).getLogicLink();

        String r1 = chain.apply("xiaofuge", new HashMap<>());   // 走完全链
        String r2 = chain.apply("root", new HashMap<>());      // 在节点2收口
        System.out.println("model2 → " + r1);
        System.out.println("model2 → " + r2);

        assertEquals("校验通过:xiaofuge", r1);
        assertEquals("黑名单用户，链终止", r2);
    }
}
