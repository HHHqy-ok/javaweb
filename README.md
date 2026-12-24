# 面鉴 MockLens · AI 模拟面试与能力诊断系统

一个前后端分离的模拟面试训练平台：选岗位 → 逐题作答 → 动态追问 → 六维评分 → 能力报告 → 弱项专练 → 成长档案。
评分完全本地化、可复现，每条结论都能指回用户的原始回答。

> 当前版本：v1.6（10 个岗位、8 类题型、300 道题 **762 种问法**（每岗位均衡 30 题）；同一考点按场次换角度提问，题库里可逐条切换；含账号体系、题库中心、弱项专练、简历解析、档案分页、能力成长、多业务多角色、选岗决策）

---

## 一、功能一览

| 模块 | 说明 |
|---|---|
| 账号体系 | 注册 / 登录 / 退出，PBKDF2 加盐存密码，令牌 7 天有效，会话按用户隔离 |
| 岗位与组卷 | 10 个岗位（技术研发 4 · 数据产品设计 3 · 运营市场职能 3），按岗位权重与难度自动组卷；支持指定题目组卷 |
| 面试间 | 逐题作答、动态追问（浅答追问 / 深答继续 / 偏题拉回）、断点续答、语音输入 |
| 评分引擎 | 六维打分（专业准确度 / 思考深度 / 逻辑严谨性 / 表达清晰度 / 沟通应变 / 岗位匹配）+ 证据链 |
| 能力报告 | 总分与等级、六维雷达、原话摘录与缺项、七天改进计划 |
| 题库中心 | 8 类题型（专业基础 / 项目深挖 / 场景设计 / 危机处理 / 权衡取舍 / 材料审阅 / 行为面 / 开放讨论）按岗位筛选，支持关键词搜索、收藏、勾选成组一键开练 |
| 弱项专练 | 按本场最低两维自动重新组卷 |
| 训练档案 | 分页列表、成长曲线、各维均值、最高分，支持删除 |
| 简历上传 | 上传 docx / txt / md 或粘贴文本，识别技能词，推荐岗位与题目，一键组卷 |

---

## 二、技术栈

**后端**

- Java 17、Spring Boot 3.2.5
- Spring Web（REST）、Spring Data JPA / Hibernate
- H2 文件数据库（MODE=MySQL，可平滑切换 MySQL）
- Bean Validation、Spring Boot Actuator
- 自研拦截器鉴权（Bearer Token）、全局异常处理
- JUnit 5 + MockMvc + Spring Boot Test

**前端**

- Vue 3（Composition API）、Vite
- Vue Router、Pinia、Axios
- Canvas 2D 自绘雷达图与趋势图
- Web Speech API（语音识别）

---

## 三、目录结构

```
mocklens/
├── README.md                      本文件
├── 源码/
│   ├── backend/                   Spring Boot 后端
│   │   ├── pom.xml
│   │   └── src/
│   │       ├── main/java/com/mocklens/
│   │       │   ├── common/        统一异常与错误结构
│   │       │   ├── config/        拦截器、Web 配置
│   │       │   ├── domain/        实体：User / Token / Session / Turn
│   │       │   ├── dto/           请求对象
│   │       │   ├── engine/        评分引擎（纯函数）
│   │       │   ├── kb/            知识库加载
│   │       │   ├── repo/          JPA 仓库
│   │       │   ├── service/       业务：鉴权 / 面试 / 简历解析
│   │       │   └── web/           REST 控制器
│   │       ├── main/resources/
│   │       │   ├── application.yml
│   │       │   ├── kb/knowledge-base.json   本地知识库
│   │       │   └── static/                   前端构建产物
│   │       └── test/java/com/mocklens/
│   │           ├── ScoringEngineTest.java    评分口径回归
│   │           └── ApiIntegrationTest.java   接口集成测试
│   └── frontend/                  Vue 3 前端
│       ├── package.json
│       ├── vite.config.js
│       └── src/
│           ├── api/               接口层（含浏览器内离线实现）
│           ├── components/        雷达图、趋势图
│           ├── mock/              知识库副本（离线版用）
│           ├── router/            路由与守卫
│           ├── stores/            Pinia：全局状态、登录态
│           ├── styles/            全局样式
│           ├── utils/             格式化
│           └── views/             9 个页面
├── 在线体验版/                    纯静态免安装版（单文件 HTML）
├── 项目材料/                      概要、方案、PPT、视频、界面图
└── 提交包/                        按提交要求整理好的完整交付目录
```

---

## 四、快速开始

### 方式一：直接运行 jar（推荐，无需 Maven）

```bash
cd 源码/backend
java -jar target/mocklens-server.jar --server.port=8080
```

浏览器打开 <http://localhost:8080>。

- 需要 JDK 17 及以上
- 首次启动会在**当前目录**生成 `data/` 文件夹（H2 数据库），不要删除
- 演示账号：`demo / 123456`，也可以自行注册

### 方式二：IDEA / Maven

```bash
cd 源码/backend
mvn spring-boot:run
```

或用 IDEA 打开 `源码/backend`，运行 `MockLensApplication`。

### 方式三：前端开发模式（前后端分离调试）

```bash
# 终端 1：后端（8080）
cd 源码/backend && mvn spring-boot:run

# 终端 2：前端（5173，已配置 /api 代理到 8080）
cd 源码/frontend
npm install
npm run dev
```

访问 <http://localhost:5173>。

### 方式四：免安装单文件

双击 `在线体验版/面鉴MockLens-在线体验.html` 即可，不需要 JDK、不需要起服务。
评分、组卷、报告逻辑在浏览器内运行，数据存 `localStorage`。

---

## 五、构建

```bash
# 后端：打可执行 jar（前端产物需先构建到 src/main/resources/static）
cd 源码/backend
mvn clean package -DskipTests

# 前端：三套产物
cd 源码/frontend
npm install
npm run build           # 常规版，产物 dist/，供后端同源部署
npm run build:offline   # 在线体验版，产物 dist-offline/
npm run build:single    # 单文件版，产物 dist-single/，再执行 python _inline.py 内联
```

---

## 六、测试

```bash
cd 源码/backend
mvn test
```

当前结果：**86 个用例全部通过**（评分引擎、接口集成、能力成长、业务线角色、模型话术、选岗决策、选岗追问与账号安全、面试官模式、知识库查询、学习工具箱、管理端治理）。全部 64 个接口均有接口级测试覆盖（64/64）。

| 测试类 | 覆盖内容 |
|---|---|
| `ScoringEngineTest` | 知识库加载完整性、完整回答与空泛回答的分差、追问阈值 |
| `ApiIntegrationTest` | 未带令牌 401、注册/登录/重复注册/错误密码/退出后失效、参数校验 400、指定题目组卷、作答到结算产出六维报告、越权访问返回 404、档案分页结构、简历文本解析、txt 上传、过短文本 400 |
| `StatsApiTest` | 能力总览/雷达/趋势/弱项四组接口的空数据零值、真实评分口径、进步斜率、账号隔离 |
| `BizRoleTest` | 管理员注册邀请码校验、业务线岗位白名单、岗位化追问风格差异、跨账号隔离 |
| `LlmInterviewerTest` / `OpenAiCompatClientTest` | 岗位画像注入提示词、模型不可用时规则话术降级、OpenAI 兼容客户端解析 |
| `AdviceApiTest` | 选岗适配度排行降序与零值、下一场计划字段、业务线白名单过滤、账号隔离、未登录 401 |
| `AdviceAskApiTest` | 选岗追问（指定岗位/跨岗位比较/空问题 400/未知岗位 400/未登录 401）、资料修改、管理员用户列表 403 边界、登录连续失败锁定 |

集成测试使用内存 H2（`jdbc:h2:mem:mocklens-*-test`），不会污染运行库。端到端与 UI 走查脚本见 `tests/`，原始结果在 `tests/results/`。

---

## 七、接口概览

完整说明见 `docs/接口文档.md`。

| 方法 | 路径 | 说明 | 需登录 |
|---|---|---|---|
| POST | `/api/auth/register` | 注册 | 否 |
| POST | `/api/auth/login` | 登录 | 否 |
| GET | `/api/auth/me` | 当前用户 | 是 |
| POST | `/api/auth/logout` | 退出并吊销令牌 | 是 |
| GET | `/api/meta` | 岗位、维度、题型等元数据 | 是 |
| GET | `/api/kb/questions?pos=` | 题库列表 | 是 |
| GET | `/api/kb/questions/{id}` | 题目详情 | 是 |
| GET | `/api/kb/units?pos=` | 知识单元 | 是 |
| GET | `/api/kb/search?q=&pos=&limit=` | 知识库检索 | 是 |
| POST | `/api/resume/parse` | 上传简历（multipart） | 是 |
| POST | `/api/resume/parse-text` | 粘贴简历文本解析 | 是 |
| POST | `/api/sessions` | 开始一场面试 | 是 |
| GET | `/api/sessions?page=&size=` | 档案分页 | 是 |
| GET | `/api/sessions/{id}` | 会话详情（断点续答） | 是 |
| POST | `/api/sessions/{id}/answers` | 提交一轮作答 | 是 |
| POST | `/api/sessions/{id}/finish` | 结算 | 是 |
| GET | `/api/sessions/{id}/report` | 报告 | 是 |
| POST | `/api/sessions/{id}/retrain` | 弱项专练组卷 | 是 |
| DELETE | `/api/sessions/{id}` | 删除记录 | 是 |
| GET | `/api/stats/overview\|radar\|trend\|weakness` | 能力成长分析（总览/雷达/趋势/弱项） | 是 |
| GET | `/api/admin/overview\|sessions` | 管理员跨学员汇总（仅 admin 角色） | 是 |
| GET | `/api/admin/users` | 用户管理：全部账号及训练概况（仅 admin 角色） | 是 |
| GET | `/api/advice/positions?biz=` | 岗位适配度排行 | 是 |
| GET | `/api/advice/next?biz=` | 下一场训练计划（岗位/强度/聚焦维度/追问风格） | 是 |
| POST | `/api/advice/ask` | 选岗追问：围绕岗位继续提问，模型不可用时规则话术兜底 | 是 |
| POST | `/api/auth/profile` | 修改昵称与业务线（多业务切换） | 是 |
| POST | `/api/interviewer/start` | 面试官模式开局：生成「只准备一半」的缺陷候选人 | 是 |
| POST | `/api/interviewer/{id}/ask` | 面试官模式提问：命中隐藏考点关键词即逼候选人说出来 | 是 |
| POST | `/api/interviewer/{id}/next` | 面试官模式换下一题（最后一题后自动收卷） | 是 |
| POST | `/api/interviewer/{id}/finish` | 面试官模式收卷：挖掘率/结构化问法/重复度合成提问质量分 | 是 |
| POST | `/api/mistakes/sync` | 错题本：从最近报告同步缺失考点（补练后自动掌握） | 是 |
| GET | `/api/mistakes` `/api/mistakes/summary` | 错题列表（按状态/岗位过滤）与汇总 | 是 |
| POST | `/api/mistakes/{id}/master` | 标记/取消已掌握 | 是 |
| POST | `/api/goals` | 训练目标：岗位目标分/场次，同岗位覆盖 | 是 |
| GET | `/api/goals` `/api/goals/progress` | 目标列表（实时进度）与聚合进度 | 是 |
| DELETE | `/api/goals/{id}` | 删除目标 | 是 |
| POST | `/api/notes` | 学习笔记新增 | 是 |
| GET | `/api/notes` | 笔记列表 | 是 |
| DELETE | `/api/notes/{id}` | 删除笔记 | 是 |
| POST | `/api/checkins` | 每日打卡（幂等，连续天数） | 是 |
| GET | `/api/checkins` | 打卡状态与连续天数 | 是 |
| POST | `/api/auth/password` | 修改密码（验旧密码，新密码≥8位） | 是 |
| GET | `/api/sessions/{id}/transcript` | 逐轮对话记录：按题分组，含每轮原话与覆盖率 | 是 |
| GET | `/api/sessions/{id}/export` | 评分审计卡导出（markdown 文本） | 是 |
| POST | `/api/feedback` | 用户反馈提交 | 是 |
| GET | `/api/admin/dims` | 管理员：六维跨学员分布（低/中/高三档人数） | 是(admin) |
| GET | `/api/admin/goals` | 管理员：全员训练目标与达成进度 | 是(admin) |
| GET | `/api/admin/feedback` | 管理员：查看用户反馈 | 是(admin) |

> 账号安全：同一账号连续 5 次登录失败将临时锁定 10 分钟（内存级，返回 429）。

---

## 八、数据与隐私

- 所有数据存放在本机 H2 文件库，不上传任何第三方服务
- 密码只存 PBKDF2 派生值（12 万次迭代 + 16 字节随机盐），不存明文
- 语音识别调用浏览器本地能力，音频不上传
- 不需要邮箱、手机号等个人信息

---

## 九、说明

- 界面与配图中的演示数据均为构造的测试内容
- 部分视觉素材由 AI 辅助生成，业务逻辑、评分算法与前后端代码为自主实现
- 知识库 `knowledge-base.json` 为本地结构化数据，可自行扩充题目与岗位

---

## 十、常见问题

**Q：双击 `index.html` 为什么是空白？**
前端是 Vue SPA，用 `file://` 打开会被浏览器拦截模块加载。请用 jar 启动后访问 `http://localhost:8080`，或直接打开 `在线体验版` 里的单文件 HTML。

**Q：端口被占用？**
`java -jar mocklens-server.jar --server.port=8081`。

**Q：换 MySQL？**
改 `application.yml` 的 `spring.datasource` 四项（url / driver / username / password），`ddl-auto` 保持 `update` 即可自动建表。

**Q：数据存在哪？**
jar 所在目录的 `data/mocklens.mv.db`。删除该文件即清空全部数据。


---

## 附：v1.2 五维评分标准对照

依据项目推进检查表的五维评分标准（实用性 25% / 创新性 15% / 完整度 25% / 难度 15% / 团队合作与项目管理 20%），系统新增「评审与过程」页面：`#/review`。该页把需求—功能—证据、具名竞品对照、主链路闭环、技术难点验证、周任务动态评分集中展示，并内置五维分数重算。`启动.bat` 同步增强为自动探测 JDK 17、校验 JVM 完整性和端口占用提示；完整对照见《项目优化说明》。


---

## 附：v1.3 能力成长分析

新增「能力成长」页（`#/stats`）与四组统计接口（`GET /api/stats/overview|radar|trend|weakness`），把分散在各场报告中的六维评分与失分标签聚合为持续成长画像：能力总览（场次/均分/进步幅度/活跃度）、六维雷达（均值/环比/达标度/强弱项）、成长曲线（总分与六维时间序列）、弱项聚合（高频缺失考点与复习建议）。全部按账号隔离，只读复用已固化评分数据；新补 6 个单元测试与 21 项端到端验收，全量测试 44 项通过。在线体验版用本地数据实现了同口径的简化统计。


---

## 附：v1.4 多用户多业务迭代

系统升级为「一套引擎、多条业务线、两类角色」：新增学员/管理员角色（管理员需用邀请码注册，系统预置 admin/Admin@123456 演示账号），新增校园实训/企业招聘/个人练习三条业务线（各有岗位白名单、推荐强度与关注指标），会话记录业务线与来源，管理员可跨学员查看汇总看板（#/admin）。追问引擎把岗位 caliber 真正注入模型提示词与规则话术，后端岗压机制、测试岗压覆盖率，风格差异明显。新增系统内「测试看板」（#/quality）把测试结果与证据现场可视化。新增 6 项业务线角色单测与 22 项端到端验收，全量 50 项单测通过。


---

## 附：v1.6 选岗决策

新增「选岗决策」接口组（`GET /api/advice/positions|next`），把「回望过去」的能力成长升级为「决定下一步」：岗位适配度排行综合历史均分（70%）与岗位权重维度上的能力倾向（30%），给出 `fit` 分、档位与建议动作并按适配度降序；下一场训练计划结合业务线默认强度/题量，按「岗位权重 × 距达标线差距」挑出两个聚焦维度，并从岗位 caliber 提炼一句岗位化追问风格提示。未练过的岗位给保守参考分，空数据返回结构完整的默认计划，全部按账号隔离。新增 `AdviceApiTest` 6 项单测（空数据零值、真实成绩口径、业务线白名单、账号隔离、未登录 401），全量 **56 项单测通过**。本轮同时把整套参赛文档（md/docx/pdf）整理进仓库 `docs/`，与源码同版本交付。

---

## 附：v2.0 演示数据与面试间即时反馈

新增「演示数据种子」（`DemoDataSeeder`）：全新库首次启动时走正式服务链路（开考→作答→结算→错题同步）给预置账号生成 11 天使用历史——多场已评分面试、错题本、训练目标、打卡、笔记与反馈，统计页/成长曲线/管理端一打开即有真实口径数据；三条安全边界：`MOCKLENS_DEMO_SEED` 可关、内存库（测试）不播种、已有数据的库一条不动。面试间新增「考点即时反馈」：作答后当场展示引擎命中的与缺失的考点，评分从"事后审判"前移为现场指导；追问条单独高亮（带「追问」徽标），模型混段口播不再重复。在线体验版补齐面试官模式（本地反向引擎与后端同口径）并重新构建单文件版。新增 `DemoDataSeeder`（种子边界），全量 **86 项单测 + 84 项端到端 + 7 页 UI 走查全部通过**（178/178，见测试报告 v2.0）。

---

## 附：v2.1 考点掌握度与目标预测

新增 `MasteryService`（v2.1）：**考点掌握度追踪**采用贝叶斯知识追踪（BKT）简化模型——按时间顺序吸收每轮作答的「命中/缺失」证据，逐考点估算潜在掌握概率（学习率 0.22、失误率 0.10、猜对率 0.18、封顶 0.98），并按艾宾浩斯遗忘曲线对 45 天未练考点做半衰期衰减；成长页新增「考点掌握度矩阵」热力视图，最薄弱考点排最前。**目标达成预测**对历场总分做最小二乘线性回归，结合目标分输出「还差几场、约什么日期」，R²<0.5 明确提示波动仅供参考；预测尊重用户设置的训练目标分，无目标时按 75 达标线。新接口 `GET /api/stats/mastery`、`GET /api/stats/forecast`；在线体验版同口径实现。纯函数数学性质（单调性/半衰期/回归数值）与接口方向性由 `MasteryApiTest` 8 项用例把关，全量回归见测试报告。

---

## 附：v2.2 面试官模式互证（两角色训练结果互相印证）

面试官模式升级为「互证」闭环（v2.2）：开局注入用户自己的被面试历史——从已固化报告的 evidence 提取反复缺失的考点（带次数、原题与**原话引用**），盘问页顶部列出「带着你的漏洞去盘问」清单；追问问到其中某个考点时当场点破（「这题正问在你自己上次失分的考点上」）；收卷新增**互证报告**——历史缺失考点按「这次问出来了 / 两个角色都漏掉」分组，后者被判定为「真漏洞」优先重练，前者说明你其实知道正确答案长什么样。被面试练「怎么答」、面试官练「怎么问」，两个角色的训练结果从此可以互相印证。离线版同口径实现；`InterviewerApiTest` 新增 2 项用例（无历史降级提示、互证报告与历史缺失考点对齐）。

---

## 附：v2.3 漏洞生命周期闭环 + 追问链深度引擎

面试官模式完成从「发现漏洞」到「追踪到修复」的闭环（v2.3）：新增 `LoopholeEntity`（`iv_loophole` 表）跨会话持久化互证真漏洞——收卷时「两个角色都漏掉」的考点自动**沉淀进错题本**（走原有错题→专项练习→自动销账闭环）并生成**下一场重练计划**（每个真漏洞配一道题库具体题 + 执行说明）；新接口 `GET /api/interviewer/loopholes` 输出漏洞追踪板，修复判定自动化（掌握度 ≥60 或连续两轮互证都能问出 → 已修复）。盘问引擎升级为**追问链**：隐藏考点分浅层/深层两层，深层话题要先挖出浅层才肯暴露（候选人本能回避挡回），连续扑空逐级不耐烦提示换话题，同一题两轮以上命中给链深度加成（+5/题，封顶 +10）。离线版同口径实现。`InterviewerApiTest` 9→13 例，全量 **100 项单测 + 84 项端到端 + 7 页 UI 走查全部通过**（191/191）。

---

## 附：v2.3 漏洞生命周期闭环 + 追问链深度引擎

面试官模式完成从「发现漏洞」到「追踪到修复」的闭环（v2.3）：新增 `LoopholeEntity`（`iv_loophole` 表）跨会话持久化互证真漏洞——收卷时「两个角色都漏掉」的考点自动**沉淀进错题本**（走原有错题→专项练习→自动销账闭环）并生成**下一场重练计划**（每个真漏洞配一道题库具体题 + 执行说明）；新接口 `GET /api/interviewer/loopholes` 输出漏洞追踪板，修复判定自动化（掌握度 ≥60 或连续两轮互证都能问出 → 已修复）。盘问引擎升级为**追问链**：隐藏考点分浅层/深层两层，深层话题要先挖出浅层才肯暴露（候选人本能回避挡回），连续扑空逐级不耐烦提示换话题，同一题两轮以上命中给链深度加成（+5/题，封顶 +10）。离线版同口径实现。`InterviewerApiTest` 9→13 例，全量 **100 项单测 + 84 项端到端 + 7 页 UI 走查全部通过**（191/191）。
