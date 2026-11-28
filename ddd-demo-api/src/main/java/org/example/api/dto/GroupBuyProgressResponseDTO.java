package org.example.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

/**
 * 拼团进度应答对象（单个小组）
 * <p>
 * 对外只暴露前台拼团位需要的字段：还差几人、拼单截止时间、已参团人。
 * </p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupBuyProgressResponseDTO {

    /** 拼单组队ID */
    private String teamId;

    /** 拼团目标人数 */
    private Integer targetCount;

    /** 已锁单人数（含未支付占位） */
    private Integer lockCount;

    /** 已支付完成人数 */
    private Integer completeCount;

    /** 还差几人成团 */
    private Integer remainCount;

    /** 拼单有效截止时间 */
    private Date validTime;

    /** 已参团人（用户ID） */
    private List<String> memberUserIdList;

}
