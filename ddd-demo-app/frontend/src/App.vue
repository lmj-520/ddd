<script setup>
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { queryMarketConfig, lockMarketPayOrder, queryGroupBuyProgress, errorText } from './api'

/* ---------------- 状态 ---------------- */
const form = reactive({
  userId: 'user900',
  goodsId: '9890001',
  source: 's01',
  channel: 'c01',
  teamId: '',
  outTradeNo: '',
  notifyUrl: 'http://127.0.0.1:9999/callback'
})

const market = ref(null)        // 试算结果
const marketError = ref('')     // 试算错误
const order = ref(null)         // 锁单结果
const orderError = ref('')      // 锁单错误
const teamList = ref([])        // 可参团小组
const teamError = ref('')       // 小组列表错误
const loading = reactive({ market: false, order: false, team: false })
const logs = ref([])

/** 倒计时基准时间：每秒推进一次，让各小组的剩余时间实时跳动 */
const now = ref(Date.now())
const timer = setInterval(() => { now.value = Date.now() }, 1000)
onBeforeUnmount(() => clearInterval(timer))

/** 生成一个 12 位以内的外部交易单号（后端列限长 12） */
const genTradeNo = () => 'ft' + Date.now().toString().slice(-8)

/* ---------------- 交互 ---------------- */
const loadMarket = async () => {
  loading.market = true
  marketError.value = ''
  try {
    const res = await queryMarketConfig({
      userId: form.userId,
      goodsId: form.goodsId,
      source: form.source,
      channel: form.channel
    })
    pushLog('试算 query_group_buy_market_config', res)
    if (res.code === '0000') {
      market.value = res.data
      order.value = null
      orderError.value = ''
      await loadTeams(res.data.activityId)
    } else {
      market.value = null
      teamList.value = []
      marketError.value = errorText(res.code, res.info)
    }
  } catch (e) {
    market.value = null
    marketError.value = '请求失败：' + e.message
  } finally {
    loading.market = false
  }
}

/** 拉取该活动下可参团的小组列表 */
const loadTeams = async (activityId) => {
  if (!activityId) { teamList.value = []; return }
  loading.team = true
  teamError.value = ''
  try {
    const res = await queryGroupBuyProgress({ activityId })
    pushLog('拼团列表 query_group_buy_progress', res)
    if (res.code === '0000') {
      teamList.value = res.data || []
    } else {
      teamList.value = []
      teamError.value = errorText(res.code, res.info)
    }
  } catch (e) {
    teamList.value = []
    teamError.value = '请求失败：' + e.message
  } finally {
    loading.team = false
  }
}

const submitOrder = async (teamId) => {
  loading.order = true
  orderError.value = ''
  const tradeNo = form.outTradeNo || genTradeNo()
  const joinTeamId = teamId !== undefined ? teamId : form.teamId
  try {
    const res = await lockMarketPayOrder({
      userId: form.userId,
      goodsId: form.goodsId,
      source: form.source,
      channel: form.channel,
      outTradeNo: tradeNo,
      notifyUrl: form.notifyUrl,
      teamId: joinTeamId || undefined
    })
    pushLog('锁单 lock_market_pay_order', res)
    if (res.code === '0000') {
      order.value = res.data
      form.outTradeNo = tradeNo
      // 开新团成功后自动回填团号，便于演示「加入已有团」
      if (!joinTeamId) form.teamId = res.data.teamId
      // 团成员与占位人数已变化，刷新小组列表
      if (market.value) await loadTeams(market.value.activityId)
    } else {
      order.value = null
      orderError.value = errorText(res.code, res.info)
    }
  } catch (e) {
    order.value = null
    orderError.value = '请求失败：' + e.message
  } finally {
    loading.order = false
  }
}

/** 参与某个已有团 */
const joinTeam = (teamId) => {
  form.teamId = teamId
  submitOrder(teamId)
}

/** 加入已有团：清空团号即回到开新团 */
const joinNewTeam = () => {
  form.teamId = ''
}

const pushLog = (title, res) => {
  logs.value.unshift({
    time: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
    title,
    code: res.code,
    info: res.info,
    ok: res.code === '0000'
  })
  if (logs.value.length > 30) logs.value.pop()
}

/* ---------------- 展示辅助 ---------------- */
/** 后端返回的是带时区偏移的 ISO8601 字符串，转本地时间展示 */
const fmtTime = (iso) => {
  if (!iso) return '-'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

const money = (v) => (v === null || v === undefined ? '-' : Number(v).toFixed(2))

/**
 * 是否可参与本活动。
 * 后端 isEnable 已含人群命中结果：活动限人群（tag_scope=1）且当前用户未命中时为 false。
 */
const canJoin = computed(() => (market.value ? market.value.isEnable !== false : true))

/** 展示价：命中目标人群看试算后的优惠价，否则只展示原价 */
const displayPrice = computed(() => {
  if (!market.value) return null
  return canJoin.value ? market.value.payPrice : market.value.originalPrice
})

const saveAmount = computed(() => {
  if (!market.value) return null
  return Number(market.value.originalPrice) - Number(market.value.payPrice)
})

const activityId = computed(() => (market.value ? market.value.activityId : '-'))

/** 拼团倒计时：剩余秒数，格式 HH:MM:SS */
const countdown = (validTime) => {
  if (!validTime) return '00:00:00'
  const end = new Date(validTime).getTime()
  if (Number.isNaN(end)) return '00:00:00'
  let sec = Math.floor((end - now.value) / 1000)
  if (sec < 0) sec = 0
  const p = (n) => String(n).padStart(2, '0')
  return `${p(Math.floor(sec / 3600))}:${p(Math.floor((sec % 3600) / 60))}:${p(sec % 60)}`
}

/** 头像占位：从用户ID派生稳定的色相与首字 */
const avatarOf = (userId) => {
  const s = String(userId || '')
  let hash = 0
  for (let i = 0; i < s.length; i++) hash = (hash * 31 + s.charCodeAt(i)) % 360
  return { bg: `hsl(${hash}, 62%, 52%)`, text: s.slice(-2) }
}

/** 展示名：用户ID去掉 user 前缀 */
const nicknameOf = (userId) => {
  const s = String(userId || '')
  return s.startsWith('user') ? s.slice(4) : s
}
</script>

<template>
  <div class="shell">
    <!-- 顶部 -->
    <header class="topbar">
      <div class="brand">
        <div class="brand-mark">拼</div>
        <div>
          <h1>拼团营销平台</h1>
          <p>ddd-demo · DDD 拼团结算试算系统</p>
        </div>
      </div>
      <div class="topbar-meta">
        <span class="chip">后端 <b>127.0.0.1:8091</b></span>
        <span class="chip">商品 <b>{{ form.goodsId }}</b></span>
        <span class="chip">用户 <b>{{ form.userId }}</b></span>
      </div>
    </header>

    <div class="grid">
      <!-- 左列 -->
      <div>
        <!-- 前台商品页预览 -->
        <section class="card">
          <div class="card-title">
            <h2>前台商品页</h2>
            <span class="tag">POST /index/query_group_buy_market_config</span>
          </div>

          <template v-if="market">
            <div class="shop">
              <!-- 商品主图 -->
              <div class="shop-cover">
                <img v-if="market.imageUrl" :src="market.imageUrl" :alt="market.goodsName" />
                <span v-else>{{ market.goodsName || '商品封面' }}</span>
              </div>

              <!-- 标题 + 优惠标签 -->
              <div class="shop-head">
                <h3 class="shop-title">{{ market.goodsName }}</h3>
                <div class="shop-promo">
                  <template v-if="canJoin">
                    <span class="promo-badge">大促优惠</span>
                    <span class="promo-text">
                      直降 <b>¥{{ money(saveAmount) }}</b>，{{ market.targetCount }}人成团，参与马上抢
                    </span>
                  </template>
                  <template v-else>
                    <span class="promo-badge off">未达活动人群</span>
                    <span class="promo-text off">
                      当前账号不在活动目标人群内，仅可原价购买
                    </span>
                  </template>
                </div>
              </div>

              <!-- 价格 -->
              <div class="shop-price">
                <span class="p-now"><small>¥</small>{{ money(displayPrice) }}</span>
                <span v-if="canJoin" class="p-old">¥{{ money(market.originalPrice) }}</span>
                <span v-if="canJoin" class="p-tag">拼团价</span>
              </div>

              <!-- 可参团小组 -->
              <div class="shop-teams">
                <div class="teams-head">
                  <span class="teams-title">{{ teamList.length }} 个小组正在拼团</span>
                  <span class="teams-hint">成团后自动支付并通知</span>
                </div>

                <div v-if="loading.team" class="teams-empty">加载小组列表…</div>
                <div v-else-if="teamError" class="teams-empty err">{{ teamError }}</div>
                <div v-else-if="!teamList.length" class="teams-empty">
                  暂无进行中的小组，点下方「开团购买」发起第一个团
                </div>

                <div v-for="team in teamList" :key="team.teamId" class="team-row">
                  <div class="team-avatars">
                    <span
                      v-for="(uid, i) in team.memberUserIdList"
                      :key="uid"
                      class="avatar"
                      :style="{ background: avatarOf(uid).bg }"
                    >{{ avatarOf(uid).text }}</span>
                  </div>
                  <div class="team-info">
                    <div class="team-name">
                      {{ nicknameOf((team.memberUserIdList || [])[0]) || '团成员' }}
                    </div>
                    <div class="team-sub">
                      组队仅剩 <b>{{ team.remainCount }}</b> 人，拼单即将结束
                      <span class="team-timer">{{ countdown(team.validTime) }}</span>
                    </div>
                  </div>
                  <button
                    class="team-join"
                    :disabled="loading.order || !canJoin"
                    :title="canJoin ? '' : '您不在活动人群内，无法参与拼团'"
                    @click="joinTeam(team.teamId)"
                  >
                    {{ canJoin ? '参与拼团' : '不可参团' }}
                  </button>
                </div>
              </div>

              <!-- 底部操作条 -->
              <div class="shop-bar">
                <div class="bar-price">
                  <span class="bar-now"><small>¥</small>{{ money(displayPrice) }}</span>
                  <span v-if="canJoin" class="bar-old">¥{{ money(market.originalPrice) }}</span>
                </div>
                <button
                  class="bar-cta"
                  :disabled="loading.order || !canJoin"
                  :title="canJoin ? '' : '您不在活动人群内，无法参与拼团'"
                  @click="submitOrder('')"
                >
                  {{ loading.order ? '提交中…' : (canJoin ? `开团购买 ¥${money(displayPrice)}` : '不在活动人群，无法参团') }}
                </button>
              </div>

              <!-- 商品元信息 -->
              <dl class="shop-meta">
                <dt>商品 ID</dt><dd>{{ market.goodsId }}</dd>
                <dt>来源 source</dt><dd>{{ market.source || '-' }}</dd>
                <dt>渠道 channel</dt><dd>{{ market.channel || '-' }}</dd>
                <dt>活动 ID</dt><dd>{{ activityId }}</dd>
                <dt>成团人数</dt><dd>{{ market.targetCount }} 人</dd>
                <dt>活动开始</dt><dd>{{ fmtTime(market.startTime) }}</dd>
                <dt>活动结束</dt><dd>{{ fmtTime(market.endTime) }}</dd>
                <dt>前台可见</dt><dd>{{ market.isVisible ? '是' : '否' }}</dd>
                <dt>是否可参与</dt><dd>{{ canJoin ? '是' : '否（未命中活动人群）' }}</dd>
              </dl>
            </div>
          </template>

          <template v-else-if="marketError">
            <div class="result err">
              <div class="result-head">试算失败</div>
              <div>{{ marketError }}</div>
            </div>
          </template>

          <div v-else class="empty">尚未试算，点击右侧「查询营销配置」获取商品页</div>
        </section>

        <!-- 锁单结果 -->
        <section v-if="order || orderError" class="card">
          <div class="card-title">
            <h2>下单结果</h2>
            <span class="tag">POST /trade/lock_market_pay_order</span>
          </div>
          <div v-if="order" class="result ok">
            <div class="result-head">锁单成功</div>
            <dl class="kv">
              <dt>团号 teamId</dt><dd>{{ order.teamId }}</dd>
              <dt>订单号 orderId</dt><dd>{{ order.orderId }}</dd>
              <dt>原价</dt><dd>¥{{ money(order.originalPrice) }}</dd>
              <dt>优惠</dt><dd>¥{{ money(order.deductionPrice) }}</dd>
              <dt>应付</dt><dd>¥{{ money(order.payPrice) }}</dd>
              <dt>订单状态</dt><dd>{{ order.tradeOrderStatus }}（0 初始 / 1 完成 / 2 失败 / 3 退单）</dd>
            </dl>
          </div>
          <div v-else class="result err">
            <div class="result-head">锁单失败</div>
            <div>{{ orderError }}</div>
          </div>
        </section>

        <!-- 请求日志 -->
        <section class="card">
          <div class="card-title">
            <h2>接口调用日志</h2>
            <span class="tag">{{ logs.length }} 条</span>
          </div>
          <div v-if="logs.length" class="log-list">
            <div v-for="(log, i) in logs" :key="i" class="log-item" :class="log.ok ? 'ok' : 'err'">
              <span class="t">{{ log.time }}</span>
              <span>{{ log.title }}</span>
              → <span class="code">{{ log.code }}</span>
              <span>{{ log.info }}</span>
            </div>
          </div>
          <div v-else class="empty">暂无调用记录</div>
        </section>
      </div>

      <!-- 右列 -->
      <div>
        <!-- 查询条件 -->
        <section class="card">
          <div class="card-title">
            <h2>请求参数</h2>
            <span class="tag">改动后点查询可刷新商品页</span>
          </div>
          <div class="form-grid">
            <div>
              <label>用户 ID</label>
              <input v-model="form.userId" placeholder="user100" />
            </div>
            <div>
              <label>商品 ID</label>
              <input v-model="form.goodsId" placeholder="9890001" />
            </div>
            <div>
              <label>来源端 source</label>
              <input v-model="form.source" placeholder="s01" />
            </div>
            <div>
              <label>推广渠道 channel</label>
              <input v-model="form.channel" placeholder="c01" />
            </div>
          </div>
          <div class="btn-row">
            <button class="btn" :disabled="loading.market" @click="loadMarket">
              {{ loading.market ? '查询中…' : '查询营销配置' }}
            </button>
          </div>
          <p class="hint">
            人群标签 <code>tag001</code> 含 <code>user001 / user002 / user003</code>；
            活动 <code>tag_scope=1</code>（限定人群），用 <code>user001</code> 查询可见拼团价，
            用 <code>user900</code> 查询只展示原价且按钮置灰。
          </p>
        </section>

        <!-- 下单 -->
        <section class="card">
          <div class="card-title">
            <h2>拼团下单</h2>
            <span class="tag">POST /trade/lock_market_pay_order</span>
          </div>
          <div class="form-grid">
            <div>
              <label>团号 teamId（空 = 开新团）</label>
              <input v-model="form.teamId" placeholder="留空则开新团" />
            </div>
            <div>
              <label>外部交易单号（幂等键）</label>
              <input v-model="form.outTradeNo" placeholder="留空自动生成" maxlength="12" />
            </div>
            <div class="full">
              <label>回调地址 notifyUrl</label>
              <input v-model="form.notifyUrl" placeholder="成团成功后的回调地址" />
            </div>
          </div>
          <div class="btn-row">
            <button
              class="btn"
              :disabled="loading.order || (market && !canJoin)"
              :title="market && !canJoin ? '您不在活动人群内，无法参与拼团' : ''"
              @click="submitOrder(form.teamId)"
            >
              {{ loading.order ? '提交中…' : form.teamId ? '加入该团' : '开新团并锁单' }}
            </button>
            <button class="btn btn-ghost" @click="joinNewTeam">开新团</button>
          </div>

          <p class="hint">
            锁单只做<b>占位</b>（锁单人数 +1），结算接口尚未对外暴露，因此前端暂不能推进「支付成功 → 成团」。
            活动的 <code>take_limit_count=1</code>，同一用户锁一次单后再点会报 <code>E0103</code>，换用户即可继续演示；
            同一 <code>outTradeNo</code> 重复提交会命中幂等，返回同一订单。
          </p>
        </section>
      </div>
    </div>
  </div>
</template>
