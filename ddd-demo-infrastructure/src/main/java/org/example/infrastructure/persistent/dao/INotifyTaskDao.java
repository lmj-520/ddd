package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.NotifyTaskPO;

/**
 * 回调任务 DAO
 */
@Mapper
public interface INotifyTaskDao extends BaseMapper<NotifyTaskPO> {

}
