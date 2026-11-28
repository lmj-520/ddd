package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.GroupBuyOrderPO;

/**
 * 用户拼单（团维度） DAO
 */
@Mapper
public interface IGroupBuyOrderDao extends BaseMapper<GroupBuyOrderPO> {

}
