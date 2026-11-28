/**
 * 后端接口封装
 * 只对接 ddd-demo 已有的三个 HTTP 接口：
 * 1. POST /api/v1/gbm/index/query_group_buy_market_config  —— 营销试算
 * 2. POST /api/v1/gbm/trade/lock_market_pay_order             —— 拼团锁单
 * 3. POST /api/v1/gbm/trade/query_group_buy_progress          —— 可参团小组列表
 */

/** 统一响应结构：code / info / data */
const call = async (url, body) => {
  const res = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(body)
  })
  return res.json()
}

/**
 * 查询拼团营销配置（试算）
 * @param {{userId:string, goodsId:string, source:string, channel:string, activityId?:number}} query
 */
export const queryMarketConfig = (query) =>
  call('/api/v1/gbm/index/query_group_buy_market_config', query)

/**
 * 拼团锁单
 * @param {{userId:string, goodsId:string, source:string, channel:string, outTradeNo:string, notifyUrl:string, teamId?:string, activityId?:number}} request
 */
export const lockMarketPayOrder = (request) =>
  call('/api/v1/gbm/trade/lock_market_pay_order', request)

/**
 * 查询可参团小组列表
 * @param {{activityId:number}} request
 */
export const queryGroupBuyProgress = (request) =>
  call('/api/v1/gbm/trade/query_group_buy_progress', request)

/**
 * 错误码 → 人话提示。
 * 后端错误码见 org.example.types.enums.ResponseCode
 */
const ERROR_TEXT = {
  '0000': '成功',
  '0001': '系统未知异常',
  '0002': '参数非法',
  '0003': '数据索引冲突',
  E0002: '活动配置不存在',
  E0005: '拼团组队失败，记录更新为 0',
  E0006: '拼团已满，无法继续参团',
  E0007: '不在活动人群范围内，无法参与',
  E0101: '活动未生效',
  E0102: '不在活动有效时间内',
  E0103: '当前用户参与次数已达上限',
  E0104: '外部交易单号不存在或已退单',
  E0105: '渠道被黑名单拦截',
  E0106: '订单交易时间不在拼团有效期内',
  E0109: '拼团已过期，请重新组团'
}

export const errorText = (code, info) => ERROR_TEXT[code] || info || '未知错误'
