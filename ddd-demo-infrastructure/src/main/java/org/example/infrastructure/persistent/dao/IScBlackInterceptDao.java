package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.ScBlackInterceptPO;

/**
 * 渠道黑名单 DAO
 */
@Mapper
public interface IScBlackInterceptDao extends BaseMapper<ScBlackInterceptPO> {

}
