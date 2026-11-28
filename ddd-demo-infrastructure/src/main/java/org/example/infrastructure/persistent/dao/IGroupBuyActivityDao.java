package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.GroupBuyActivityPO;

/**
 * 拼团活动 DAO
 */
@Mapper
public interface IGroupBuyActivityDao extends BaseMapper<GroupBuyActivityPO> {

}
