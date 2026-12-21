# 益起来 · 社区志愿服务管理助手

「益起来」是一个面向社区志愿服务的全栈管理系统：志愿者可以发现活动、报名、签到签退、查看有效服务时长并申请时长证明；组织者可以创建与发布活动、查看脱敏名单和出勤；管理员可以审核档案、处理出勤更正、审核签发证明并查看审计日志。内置 AI 志愿服务助手，只负责查询与「准备待确认动作」，所有写操作都需要用户在确认卡上显式确认后才会在单个事务中重新校验并执行。

## 设计文档

- [开发文档](docs/益起来-社区志愿服务管理助手-开发文档.md)
- [UIUX 设计规范](docs/益起来-社区志愿服务管理助手-UIUX设计规范.md)
- [数据库 Schema](docs/build/schema.sql)

## 技术栈

- 后端：JDK 21、Spring Boot 4.1.4、Spring Security、MyBatis-Plus 3.5.19、MySQL 8+/9、Spring AI 2.0.4（OpenAI 兼容协议）、JJWT
- 前端：计划采用 Vue 3 + Vite + TypeScript（进行中）

## 目录结构

```
docs/       设计规范、开发文档、数据库脚本
backend/    Spring Boot 后端（进行中）
  src/main/java/com/yiqilai/volunteer/
    common/      统一响应、错误码、异常、请求号、加密
    config/      配置属性、核心 Bean
    security/    JWT、认证过滤器、Spring Security
    entity/      MyBatis-Plus 实体（17 张表）
    mapper/      MyBatis-Plus Mapper
    dto/         请求/响应 DTO
    service/     领域服务（认证、活动、报名、出勤、证明、管理、审计）
    controller/  REST 控制器
  src/main/resources/application.yml
```

## 当前进度

| 模块 | 状态 |
| --- | --- |
| 数据库 Schema（17 表） | 已完成（docs/build/schema.sql） |
| 认证与用户（注册/登录/刷新轮换/登出/资料） | 已实现，编译通过 |
| 活动管理（草稿/发布/取消/列表/详情/名单/出勤列表） | 已实现，编译通过 |
| 报名管理（名额并发控制/幂等/取消） | 已实现，编译通过 |
| 出勤与时长（签到/签退/异常/更正/账本/汇总/结束任务） | 已实现，编译通过 |
| 时长证明（申请快照/撤回/审核/签发/公开核验） | 已实现，编译通过 |
| 管理后台接口（档案审核/停用/用户/审计日志） | 已实现，编译通过 |
| AI 智能体（7 工具/待确认动作/确认执行/会话/限流） | 待实现 |
| 定时任务与初始化数据 | 待实现 |
| 前端志愿者端 / 管理端 | 待实现 |
| 自动化测试 | 待实现 |

> 说明：后端目前完成到业务服务与 REST 控制器层，`mvn -DskipTests compile` 编译通过；尚未连接数据库跑通端到端流程，也还未实现 AI 与前端。

## 构建后端

前置：JDK 21、Maven 3.9+、MySQL 8+。

```powershell
cd backend
mvn -DskipTests compile
```

运行需要提供环境变量（均已在 application.yml 中给出占位默认值）：

- 数据库：`DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USERNAME`、`DB_PASSWORD`
- 安全：`PII_AES_KEY`（Base64 32 字节）、`PII_BLIND_INDEX_KEY`、`JWT_PRIVATE_KEY` / `JWT_PUBLIC_KEY` 或由启动时生成
- AI（可选）：`AI_ENABLED`、`AI_BASE_URL`、`AI_API_KEY`、`AI_MODEL`

## 设计要点

- 所有时刻以 UTC `DATETIME(3)` 存储，业务日期按 `Asia/Shanghai` 计算。
- 并发报名先锁定活动行，再用条件更新 `booked_count < capacity` 预占名额，名额唯一不超卖。
- 有效时长以不可变账本 `service_minutes_ledger` 为准：签退产生 `EARN`，管理员更正产生 `ADJUST` / `REVERSE`，档案累计时长与账本保持同事务一致。
- 时长证明在申请时对账本流水做快照并计算 SHA-256，审核时重算校验，不一致标记 `STALE`。
- AI 写工具只生成待确认动作，确认后在单事务中重新校验并执行，失败按业务错误码返回。
