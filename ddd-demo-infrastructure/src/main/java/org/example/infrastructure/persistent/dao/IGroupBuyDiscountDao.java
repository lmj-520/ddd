package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.GroupBuyDiscountPO;

/**
 * 折扣配置 DAO
 */
@Mapper
public interface IGroupBuyDiscountDao extends BaseMapper<GroupBuyDiscountPO> {

}
