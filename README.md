# WisdyMES（新一代）

锂电 MES 的全新实现。架构设计见 [docs/architecture](docs/architecture/2026-10-27-WisdyMES新一代架构设计.md)。

## 第一次准备（每台开发机做一次）

需要：macOS 或 Linux、Docker、Homebrew 安装的 `openjdk@25` 和 `node@24`、Maven 3.9 以上。

```bash
brew install openjdk@25 node@24 maven
source bin/env.sh && npm install --prefix .tools --registry=https://registry.npmjs.org/ pnpm@11.28.9
```

这些工具只在本项目的命令里生效，不改全局设置。

## 常用命令

| 命令 | 作用 |
|---|---|
| `bin/dev-db up` | 启动开发数据库（PostgreSQL 18） |
| `bin/gate` | 门禁：编译、依赖检查、模块边界、全部测试。改完代码必须通过 |
| `bin/dev-server` | 启动 MES 主程序（端口 8080） |
| `source bin/env.sh && cd frontend && pnpm dev` | 启动管理端页面，浏览器打开 http://localhost:5173 |

## 默认管理员

数据库初始化脚本（`V20261031_0001__seed_admin_and_password_change_flag.sql`）会创建管理员账号：

- 用户名：`admin`
- 默认密码：`WisdyMES@2026`

所有新装系统的默认密码都相同，所以**第一次登录后必须修改密码**，改完才能使用其他功能。

## 开发新功能

先读 [CLAUDE.md](CLAUDE.md)，主数据类功能照着 [物料管理样板](docs/golden-sample.md) 写。
