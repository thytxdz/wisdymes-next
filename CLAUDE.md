# WisdyMES 开发规则（给 AI 和工程师）

这是锂电 MES 的**全新实现**，不是旧系统的改造。旧系统代码只用来查业务规则，**不得复制旧代码，也不得沿用旧表名（`TM_`、`TT_`）和旧包结构**。

架构设计以 `docs/architecture/2026-10-27-WisdyMES新一代架构设计.md` 为准。与它冲突时，先停下来问，不要自行决定。

## 改完代码的标准

运行 `bin/gate`，必须全部通过才算完成。不能为了让门禁通过而删除测试、跳过测试或放宽检查规则。

## 目录

- `backend/`：Maven 多模块。`platform`、`masterdata` 等业务模块是普通 jar；`mes-server`（以后还有 `eip`）是可运行程序。
- `frontend/`：pnpm 工作区。`apps/admin` 是管理端，`apps/pda`（以后加入）是手持端。
- `docker/`：开发用的数据库。
- `bin/`：`env.sh`（工具路径）、`gate`（门禁）、`dev-db`（开发数据库）。

## 模块铁律（第 5.2 节）

1. 模块只能依赖下层：platform ← masterdata ← 业务模块。同层模块之间只能通过**事件**或**端口**协作。
2. 每个模块是 `com.wisdytech.mes.<模块名>` 下的一个包，在 `package-info.java` 里声明职责和允许的依赖。只有模块根包里的类是公开接口，子包都是内部实现，其他模块不能引用。
3. 一张表只有一个写入模块；每个模块只写自己的 schema；**不跨 schema 做 join**。
4. 违反以上规则，`ModularityTests` 会失败。

## 数据库

- 迁移脚本放在 `<模块>/src/main/resources/db/migration/<模块名>/`，文件名格式为 `V<年月日>_<四位序号>__<英文说明>.sql`，例如 `V20261030_0001__create_platform_schema.sql`。已经提交的迁移脚本**永远不要修改**，要改就新增一个脚本。
- 表名和列名用小写加下划线的英文；数据约定（主键、审计字段、乐观锁、软删除、扩展字段 `ext`）见第 7.7 节。
- 测试使用 Testcontainers 启动的真实 PostgreSQL，不用内存数据库。

## 必须支持多实例（第 5.1 节 C16）

mes-server 和 eip 会同时跑 3 份。不要在进程内存里保存唯一的业务状态；缓存修改后要通知所有实例；定时任务加 ShedLock；文件不存本机磁盘。

## 依赖

- 只能使用第 8.6 节版本清单里的库，一种功能只用一个库。新增依赖必须先经过审批。被禁止的库写在 `backend/pom.xml` 的 enforcer 规则里。
- 后端：JSON 只用 Jackson；HTTP 客户端只用 Spring 自带的；MyBatis-Plus **只用 Lambda 写法，禁止用字符串写列名**；复杂查询写 XML。
- 不得复制第三方源码进来打补丁。

## 前端

- 界面文字一律使用翻译键，中英文语言包都要补齐（英文包的类型和中文包绑定，缺键会导致类型检查失败）。禁止在模板里直接写中文。
- 组件库用 Element Plus；大数据量表格用 vxe-table。
