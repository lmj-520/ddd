package org.example.domain.activity.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 人群标签限定范围枚举
 *
 * <p>
 * 对应 group_buy_activity 表 tag_scope 字段：
 * </p>
 * <ul>
 * <li>0 / null：不限人群 —— 所有用户都能看到活动、都能参与</li>
 * <li>1：限定人群 —— 活动对所有用户可见，但只有命中人群的用户能参与</li>
 * </ul>
 *
 * <p>
 * 说明：活动与人群标签是一对一关系（受 group_buy_activity.uq_activity_id 唯一约束限制，
 * 一个活动行只能挂一个 tag_id），因此不需要多标签的 OR/AND 组合语义。
 * </p>
 */
@Getter
@AllArgsConstructor
public enum TagScopeEnum {

    /** 不限人群，所有用户可见且可参与 */
    UNLIMITED(0, "不限人群"),

    /** 限定人群：活动可见，但仅命中人群的用户可参与 */
    PARTICIPATE_LIMIT(1, "限定人群可参与"),
    ;

    /** 限定人群 */
    public static final int CODE_PARTICIPATE_LIMIT = 1;

    private final Integer code;

    private final String info;

    /**
     * 是否配置了人群参与限制
     */
    public boolean hasParticipateLimit(Integer tagScope) {
        return tagScope != null && tagScope == CODE_PARTICIPATE_LIMIT;
    }

    /**
     * 按 code 取枚举，未知 code 视为不限人群（放行）
     */
    public static TagScopeEnum get(Integer code) {
        for (TagScopeEnum scope : values()) {
            if (scope.getCode().equals(code)) {
                return scope;
            }
        }
        return UNLIMITED;
    }

}
