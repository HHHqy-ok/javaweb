# 面鉴 MockLens · AI 模拟面试与能力诊断系统

一个前后端分离的模拟面试训练平台：**选岗位 → 逐题作答 → 动态追问 → 六维评分 → 能力报告 → 弱项专练 → 成长档案**。

评分完全本地化、可复现，不依赖任何外部模型服务，每条结论都能指回用户的原始回答。

> 题库规模：**10 个岗位 / 8 类题型 / 172 道题 / 506 种问法**，按招聘市场配比而非均分；同一考点按场次换角度提问。

---

## 一、技术栈

**后端**

- Java 17、Spring Boot 3.2.5
- Spring Web（REST）、Spring Data JPA / Hibernate
- H2 文件数据库（`MODE=MySQL`，可平滑切换 MySQL）
- Bean Validation、Spring Boot Actuator
- 自研拦截器鉴权（Bearer Token）、全局异常处理
- JUnit 5 + MockMvc + Spring Boot Test

**前端**

- Vue 3（Composition API）、Vite 5
- Vue Router、Pinia、Axios
- 原生 CSS 设计系统（无 UI 框架依赖）

---

## 二、目录结构

```
.
├── backend/                     Spring Boot 后端
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/mocklens/
│       │   ├── common/          统一异常与全局处理器
│       │   ├── config/          拦截器鉴权、Web 配置
│       │   ├── domain/          JPA 实体（用户 / 令牌 / 会话 / 轮次）
│       │   ├── dto/             请求体
│       │   ├── engine/          评分引擎（六维打分、追问决策）
│       │   ├── kb/              知识库加载与问法调度
│       │   ├── repo/            Spring Data 仓库
│       │   ├── service/         业务服务（登录 / 面试 / 简历解析）
│       │   └── web/             REST 控制器
│       ├── main/resources/
│       │   ├── application.yml
│       │   ├── kb/knowledge-base.json    题库（172 题 / 506 问法）
│       │   └── static/                   前端构建产物（随 jar 一起启动）
│       └── test/java/com/mocklens/       集成测试
└── frontend/                    Vue 3 前端
    ├── package.json
    ├── vite.config.js
    └── src/
        ├── api/                 接口封装（在线 / 离线两套实现）
        ├── components/          通用组件
        ├── mock/                离线知识库与本地评分实现
        ├── router/              路由与登录守卫
        ├── stores/              Pinia 状态
        └── views/               页面（登录 / 首页 / 面试间 / 报告 / 题库 / 档案）
```

---

## 三、快速开始

### 方式一：Maven 启动（开发常用）

```bash
cd backend
mvn spring-boot:run
```

浏览器访问 <http://localhost:8080>。

### 方式二：打包后运行

```bash
cd backend
mvn clean package -DskipTests
java -jar target/mocklens-server-1.0.0.jar --server.port=8080
```

> 首次启动会在**当前工作目录**生成 `data/` 文件夹（H2 数据库文件），请勿删除。

### 前端单独开发

```bash
cd frontend
npm install
npm run dev          # 开发服务器，默认 5173，接口代理到 8080
npm run build        # 构建产物，可复制到 backend/src/main/resources/static
```

---

## 四、默认账号

| 用户名 | 密码 |
|---|---|
| `demo` | `123456` |

启动时自动预置。注册新账号后，历史会话按用户隔离，越权访问统一返回 404。

---

## 五、主要接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/register` | 注册 |
| POST | `/api/auth/login` | 登录，返回 7 天有效令牌 |
| POST | `/api/auth/logout` | 退出 |
| GET | `/api/meta/positions` | 岗位与题型元数据 |
| GET | `/api/kb/questions` | 题库查询（岗位 / 题型 / 关键词 / 收藏） |
| POST | `/api/sessions` | 创建面试会话（组卷） |
| GET | `/api/sessions/{id}` | 恢复会话（断点续答） |
| POST | `/api/sessions/{id}/answers` | 提交作答，返回评分与追问 |
| GET | `/api/sessions/{id}/report` | 能力报告与改进计划 |
| POST | `/api/sessions/{id}/retrain` | 弱项专练组卷 |
| GET | `/api/sessions` | 训练档案（分页） |
| POST | `/api/resume/parse` | 简历上传解析（docx / txt / md） |

除注册与登录外，所有接口需携带 `Authorization: Bearer <token>`。

---

## 六、评分与追问机制

- **六维评分**：专业准确度、思考深度、逻辑严谨性、表达清晰度、沟通应变、岗位匹配。
- **证据链**：逐条给出命中要点（加分依据）与缺失要点（扣分依据），结论可追溯到原话。
- **动态追问**：浅答追问细节、深答继续加压、偏题拉回主线；同一题两轮追问不会重复同一角度。
- **问法轮换**：同一考点准备 3 种问法，按场次稳定抽取，避免背题。

---

## 七、说明

- 题库与评分规则全部内置在本地，无外部网络依赖。
- 数据库默认为 H2 文件库，切换 MySQL 只需修改 `application.yml` 的 `url / driver / username / password`。
- 前端为 Vue SPA，请通过 `http://localhost:8080` 访问；直接用 `file://` 打开会被浏览器拦截模块加载。
