package org.example.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 拼团进度查询请求
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupBuyProgressRequestDTO {

    /** 活动ID */
    private Long activityId;

}
