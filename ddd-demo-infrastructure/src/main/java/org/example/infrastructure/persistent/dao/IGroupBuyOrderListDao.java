package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.GroupBuyOrderListPO;

/**
 * 用户拼单明细（人维度） DAO
 */
@Mapper
public interface IGroupBuyOrderListDao extends BaseMapper<GroupBuyOrderListPO> {

}
