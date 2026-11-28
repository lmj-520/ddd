package org.example.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 营销锁单请求对象
 * <p>
 * 只包含调用方有权决定的字段；活动配置、价格、订单号、状态等一律由服务端
 * 计算后回填，不允许外部传入，避免价格与状态被篡改。
 * </p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LockMarketPayOrderRequestDTO {

    /** 用户ID */
    private String userId;

    /** 拼单组队ID，为空表示开新团 */
    private String teamId;

    /** 活动ID，为空时由渠道商品关联表换算 */
    private Long activityId;

    /** 商品ID */
    private String goodsId;

    /** 来源端：H5 / APP / 小程序 */
    private String source;

    /** 推广渠道 */
    private String channel;

    /** 外部交易单号，外部调用幂等键 */
    private String outTradeNo;

    /** 回调配置：回调方式（HTTP/MQ）+ 回调地址 */
    private NotifyConfigVO notifyConfigVO;

    /**
     * 兼容配置：外部仍按平铺字段传 notifyUrl 时，Jackson 会调用本 setter，
     * 自动组装成 HTTP 类型的回调配置，调用方无需改造。
     */
    public void setNotifyUrl(String url) {
        NotifyConfigVO config = new NotifyConfigVO();
        config.setNotifyType("HTTP");
        config.setNotifyUrl(url);
        this.notifyConfigVO = config;
    }

    /**
     * 兼容配置：MQ 回调方式。
     * <p>
     * 目的地（notifyMQ）在锁单阶段不落库（团表只存回调方式与回调地址），
     * 成团发消息时由服务端按配置投递，因此这里只需声明回调方式。
     * </p>
     */
    public void setNotifyMQ(String destination) {
        NotifyConfigVO config = new NotifyConfigVO();
        config.setNotifyType("MQ");
        config.setNotifyMQ(destination);
        this.notifyConfigVO = config;
    }

    /**
     * 回调配置（api 层用字符串，domain 层再转成枚举）
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NotifyConfigVO {

        /** 回调方式：HTTP / MQ */
        private String notifyType;

        /** 回调消息（MQ 目的地，格式 topic:tag） */
        private String notifyMQ;

        /** 回调地址（HTTP 回调时使用） */
        private String notifyUrl;

    }

}
