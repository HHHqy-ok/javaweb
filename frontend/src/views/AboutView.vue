<template>
  <main class="wrap wrap-narrow">
    <div class="page-head">
      <h1>方法与边界</h1>
      <p>这一页写给评审，也写给用户：分数是怎么算出来的，它算不出什么。</p>
    </div>

    <section v-if="OFFLINE" class="panel">
      <h3 class="ph"><span>00</span>关于这个在线体验版</h3>
      <p class="body">
        为了让你点开链接就能完整跑一场，后端逻辑（组卷、评分、追问、报告）被编译进了浏览器，页面仍是同一套 Vue 3 代码；
        本地部署版由 Spring Boot 3 提供完全相同的接口与 H2 持久化。两侧的评分口径、题库与报告结构一致，
        区别只在于：这里的数据存在你自己的浏览器里，换设备不会同步。
      </p>
    </section>

    <section class="panel">
      <h3 class="ph"><span>01</span>三条处理链路</h3>
      <div class="flow">
        <div class="fl">
          <b>选题</b>
          <p>岗位模型 → 题库分桶（技术 / 场景 / 项目 / 行为）→ 按强度与题量轮转抽取，保证每场都有四类题。</p>
        </div>
        <div class="fl">
          <b>追问</b>
          <p>回答的「要点覆盖率」决定走向：低于 32% 给引导式追问，高于 58% 往下压一层，其余换角度。每题最多追问两次。</p>
        </div>
        <div class="fl">
          <b>评分</b>
          <p>要点权重加权得到技术分；结构词 / 因果 / 对比得到逻辑分；机制词 / 边界词 / 数字得到深度分；JD 术语覆盖得到匹配分。</p>
        </div>
      </div>
    </section>

    <section class="panel">
      <h3 class="ph"><span>02</span>为什么强调「证据」</h3>
      <p class="body">
        大模型打分最容易出问题的地方是可解释性：给出 72 分，却说不出为什么不是 76 分。 本系统的每一维分数都能展开到<b>具体题目 + 具体要点 + 你的原话</b>，复习时看到的是"哪一层没讲到"，而不是一个数字。
        这也是我们把报告命名为「证据链」的原因。
      </p>
    </section>

    <section class="panel">
      <h3 class="ph"><span>03</span>工程实现</h3>
      <table class="tbl">
        <thead><tr><th>层次</th><th>技术选型与职责</th></tr></thead>
        <tbody>
          <tr><td>前端</td><td>Vue 3 + Vite + Vue Router + Pinia + Axios，单页应用，负责面试流程、图表与报告渲染</td></tr>
          <tr><td>服务端</td><td>Spring Boot 3 + Spring Web + Bean Validation，提供 REST 接口与会话编排</td></tr>
          <tr><td>持久化</td><td>Spring Data JPA + H2 文件库，会话与逐轮作答落库，可平滑切换到 MySQL</td></tr>
          <tr><td>知识库</td><td>岗位 / 题目 / 知识单元以 JSON 随包发布，启动时加载校验，评分不依赖在线模型</td></tr>
          <tr><td>运行监控</td><td>Spring Boot Actuator 健康检查，前端顶栏实时显示服务状态</td></tr>
        </tbody>
      </table>
    </section>

    <section class="panel">
      <h3 class="ph"><span>04</span>它能做什么，不能做什么</h3>
      <table class="tbl">
        <thead><tr><th>能做</th><th>不能做 / 需人工</th></tr></thead>
        <tbody>
          <tr><td>练习开口、熟悉岗位题型与追问节奏</td><td>替代真实面试官对"人岗匹配"的综合判断</td></tr>
          <tr><td>把模糊的"讲得不好"拆成六个可改的动作</td><td>判断简历上的经历是否真实</td></tr>
          <tr><td>随时重跑，形成可比的历史曲线</td><td>评估你未说出口的思考过程</td></tr>
          <tr><td>用岗位口径校准你的术语与表达结构</td><td>给出录用结论——那是用人方的决定</td></tr>
        </tbody>
      </table>
    </section>


    <section class="panel">
      <h3 class="ph"><span>06</span>评审与过程证据</h3>
      <p class="body">五维评分标准（实用性 25% / 创新性 15% / 完整度 25% / 难度 15% / 团队合作与项目管理 20%）已落到系统内的「评审与过程」页：痛点—功能—证据对照、具名竞品、主链路闭环、技术难点验证与周任务动态评分均可现场核对。</p>
      <router-link class="btn btn-sm btn-primary" to="/review">打开评审与过程 →</router-link>
    </section>
    <section class="panel">
      <h3 class="ph"><span>05</span>数据与隐私</h3>
      <p class="body">
        <template v-if="OFFLINE">
          作答记录写入当前浏览器的 localStorage，删除即彻底删除；语音识别由浏览器本地能力完成，音频不上传。
        </template>
        <template v-else>
          作答记录写入本机数据库文件，删除即彻底删除；语音识别由浏览器本地能力完成，音频不上传。
        </template>
        系统不要求注册，也不采集姓名、联系方式等信息。
      </p>
    </section>
  </main>
</template>

<script setup>
// 说明页本身不取业务数据，只根据构建模式决定「服务端部署」还是「在线体验版」的措辞。
import { OFFLINE } from '../api'
</script>
