package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.GroupBuyAccountPO;

/**
 * 拼团账户 DAO
 */
@Mapper
public interface IGroupBuyAccountDao extends BaseMapper<GroupBuyAccountPO> {

}
